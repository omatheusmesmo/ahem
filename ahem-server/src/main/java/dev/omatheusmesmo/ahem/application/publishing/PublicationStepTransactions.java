package dev.omatheusmesmo.ahem.application.publishing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.application.network.x.XBudgetGuard;
import dev.omatheusmesmo.ahem.application.port.LockdownRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationClaimRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationStepRepository;
import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.security.LockdownService;
import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.domain.Lockdown;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;

/**
 * Owns {@code REQUIRES_NEW} transaction boundaries for each claim preparation, step start and
 * step outcome commit so crashes never roll back already completed steps and status events fire
 * strictly after commit.
 */
@ApplicationScoped
class PublicationStepTransactions {

    private static final String ACCOUNT_NOT_CONNECTED = "The social account of this publication is not connected for its owner";

    private final PublicationRepository publications;
    private final PublicationStepRepository steps;
    private final PublicationClaimRepository claims;
    private final PublisherRegistry publishers;
    private final SchedulerConfig schedulerConfig;
    private final ApprovalConfig approvalConfig;
    private final PublishingCapsConfig capsConfig;
    private final Clock clock;
    private final XBudgetGuard xBudgetGuard;
    private final ManualTasks manualTasks;

    private final SocialAccountRepository accounts;
    private final LockdownRepository lockdown;

    PublicationStepTransactions(PublicationRepository publications, PublicationStepRepository steps,
            PublicationClaimRepository claims, PublisherRegistry publishers, SchedulerConfig schedulerConfig,
            ApprovalConfig approvalConfig, PublishingCapsConfig capsConfig, XBudgetGuard xBudgetGuard,
            ManualTasks manualTasks, LockdownRepository lockdown, SocialAccountRepository accounts, Clock clock) {
        this.publications = publications;
        this.steps = steps;
        this.claims = claims;
        this.publishers = publishers;
        this.schedulerConfig = schedulerConfig;
        this.approvalConfig = approvalConfig;
        this.capsConfig = capsConfig;
        this.xBudgetGuard = xBudgetGuard;
        this.manualTasks = manualTasks;
        this.accounts = accounts;
        this.lockdown = lockdown;
        this.clock = clock;
    }

    @Transactional(TxType.REQUIRES_NEW)
    public Optional<UUID> ownerOf(UUID publicationId) {
        return publications.findByIdAcrossOwners(publicationId).map(Publication::ownerId);
    }

    @Transactional(TxType.REQUIRES_NEW)
    PreparedRun prepare(UUID publicationId, String workerId) {
        Optional<Publication> found = publications.findByIdAcrossOwners(publicationId);
        if (found.isEmpty()) {
            claims.releaseLease(publicationId);
            return new PreparedRun(null, List.of(), List.of());
        }
        Instant now = clock.instant();
        Publication publication = found.get();
        List<PublicationStatusChanged> transitions = new ArrayList<>();
        Lockdown state = lockdown.readShared();
        if (state.active()) {
            claims.releaseLease(publicationId);
            return new PreparedRun(null, List.of(), List.of());
        }
        if (state.holds(publication)) {
            return hold(publication, now, transitions);
        }
        if (movedToALaterTime(publication, now)
                || publication.heldUntil(capsConfig.gracePeriod()).filter(now::isBefore).isPresent()) {
            claims.releaseLease(publicationId);
            return new PreparedRun(null, List.of(), List.of());
        }

        boolean approvedByAPerson = publication.status() == PublicationStatus.APPROVED;
        if (publication.status() == PublicationStatus.SCHEDULED) {
            if (approvalConfig.required() || publication.network() == Network.LINKEDIN
                    || publication.network() == Network.INSTAGRAM) {
                claims.releaseLease(publicationId);
                return new PreparedRun(null, List.of(), List.of());
            }
            PublicationStatus from = publication.status();
            publication = publication.transitionTo(PublicationStatus.APPROVED, now);
            transitions.add(new PublicationStatusChanged(publicationId, from, PublicationStatus.APPROVED, now));
        }

        if (publication.status() == PublicationStatus.APPROVED) {
            publication = publication.transitionTo(PublicationStatus.PUBLISHING, now);
            transitions.add(new PublicationStatusChanged(publicationId, PublicationStatus.APPROVED,
                    PublicationStatus.PUBLISHING, now));

            if (missedSlot(publication, approvedByAPerson && publication.approvedImmediately(capsConfig.gracePeriod()), now)) {
                return prepareNeedsAttention(publication,
                        "Scheduled slot missed maximum lateness (" + schedulerConfig.maxLateness() + ")",
                        now, transitions);
            }

            if (!ownsAccount(publication)) {
                return prepareNeedsAttention(publication, ACCOUNT_NOT_CONNECTED, now, transitions);
            }

            int cap = capsConfig.capFor(publication.network());
            long publishedLast24h = claims.countPublishedOnAccountAcrossOwners(publication.accountId(),
                    now.minus(Duration.ofHours(24)));
            if (publishedLast24h >= cap) {
                return prepareNeedsAttention(publication,
                        "Daily publishing cap (" + cap + ") reached for account", now, transitions);
            }

            if (publication.network() == Network.X) {
                publication = xBudgetGuard.priced(publication, now);
                Optional<String> budgetExceeded = xBudgetGuard.budgetExceededReason(publication);
                if (budgetExceeded.isPresent()) {
                    return prepareNeedsAttention(publication, budgetExceeded.get(), now, transitions);
                }
            }

            List<PublicationStep> existing = steps.findByPublication(publication.ownerId(), publicationId);
            if (existing.isEmpty()) {
                Optional<PublisherPort> publisher = publishers.find(publication.network(), publication.format());
                if (publisher.isEmpty()) {
                    return prepareNeedsAttention(publication,
                            "No publisher configured for " + publication.format(), now, transitions);
                }

                List<String> plannedActions = publisher.get().plan(publication);
                if (plannedActions.isEmpty()) {
                    return prepareNeedsAttention(publication, "Publisher produced an empty step plan", now, transitions);
                }

                publication = publications.save(publication);
                List<PublicationStep> newSteps = new ArrayList<>(plannedActions.size());
                for (int i = 0; i < plannedActions.size(); i++) {
                    newSteps.add(PublicationStep.pending(UUID.randomUUID(), publication.id(), i, plannedActions.get(i),
                            now));
                }
                steps.saveAll(newSteps);
                existing = List.copyOf(newSteps);
            } else {
                publication = publications.save(publication);
            }
            claims.renewLease(publicationId, workerId, now.plus(schedulerConfig.leaseDuration()));
            return new PreparedRun(publication, existing, List.copyOf(transitions));
        }

        if (publication.status() == PublicationStatus.PUBLISHING) {
            if (!ownsAccount(publication)) {
                return prepareNeedsAttention(publication, ACCOUNT_NOT_CONNECTED, now, transitions);
            }
            List<PublicationStep> existing = steps.findByPublication(publication.ownerId(), publicationId);
            if (existing.isEmpty()) {
                Optional<PublisherPort> publisher = publishers.find(publication.network(), publication.format());
                if (publisher.isEmpty()) {
                    return prepareNeedsAttention(publication,
                            "No publisher configured for " + publication.format(), now, transitions);
                }
                List<String> plannedActions = publisher.get().plan(publication);
                List<PublicationStep> newSteps = new ArrayList<>(plannedActions.size());
                for (int i = 0; i < plannedActions.size(); i++) {
                    newSteps.add(PublicationStep.pending(UUID.randomUUID(), publication.id(), i,
                            plannedActions.get(i), now));
                }
                steps.saveAll(newSteps);
                existing = List.copyOf(newSteps);
            }
            claims.renewLease(publicationId, workerId, now.plus(schedulerConfig.leaseDuration()));
            return new PreparedRun(publication, existing, List.copyOf(transitions));
        }

        claims.releaseLease(publicationId);
        return new PreparedRun(null, List.of(), List.of());
    }

    private boolean movedToALaterTime(Publication publication, Instant now) {
        return publication.status() != PublicationStatus.PUBLISHING
                && publication.scheduledAt() != null
                && publication.scheduledAt().isAfter(now);
    }

    private boolean ownsAccount(Publication publication) {
        return accounts.findById(publication.ownerId(), publication.accountId()).isPresent();
    }

    private boolean missedSlot(Publication publication, boolean waitedForTheWindow, Instant now) {
        if (publication.scheduledAt() == null) {
            return false;
        }
        Instant deadline = publication.scheduledAt().plus(schedulerConfig.maxLateness());
        if (waitedForTheWindow) {
            deadline = deadline.plus(capsConfig.gracePeriod());
        }
        return deadline.isBefore(now);
    }

    private PreparedRun hold(Publication publication, Instant now, List<PublicationStatusChanged> transitions) {
        if (publication.status() == PublicationStatus.PUBLISHING) {
            return prepareNeedsAttention(publication, LockdownService.INTERRUPTED_REASON, now, transitions);
        }
        if (publication.status() == PublicationStatus.APPROVED) {
            publications.save(publication.heldByLockdown(LockdownService.HELD_REASON, now));
            transitions.add(new PublicationStatusChanged(publication.id(), PublicationStatus.APPROVED,
                    PublicationStatus.SCHEDULED, now));
        }
        claims.releaseLease(publication.id());
        return new PreparedRun(null, List.of(), List.copyOf(transitions));
    }

    @Transactional(TxType.REQUIRES_NEW)
    Optional<PublicationStep> markStepInProgress(UUID publicationId, PublicationStep step, String workerId) {
        Optional<Publication> currentPub = publications.findByIdAcrossOwners(publicationId);
        if (currentPub.isEmpty() || currentPub.get().status() != PublicationStatus.PUBLISHING
                || lockdown.readShared().blocks(currentPub.get())) {
            claims.releaseLease(publicationId);
            return Optional.empty();
        }
        Instant now = clock.instant();
        PublicationStep updated = steps.save(step.markInProgress(now));
        claims.renewLease(publicationId, workerId, now.plus(schedulerConfig.leaseDuration()));
        return Optional.of(updated);
    }

    @Transactional(TxType.REQUIRES_NEW)
    void releaseLease(UUID publicationId) {
        claims.releaseLease(publicationId);
    }

    @Transactional(TxType.REQUIRES_NEW)
    StepCommitOutcome commitOutcome(UUID publicationId, PublicationStep step, StepResult outcome, String workerId) {
        Instant now = clock.instant();
        Publication publication = publications.findByIdAcrossOwners(publicationId)
                .orElseThrow(() -> new IllegalStateException("Publication missing during step commit: " + publicationId));

        return switch (outcome) {
            case StepResult.Done done -> handleDone(publication, step, done, workerId, now);
            case StepResult.Wait wait -> handleWait(publication, step, wait, now);
            case StepResult.Retryable retryable -> handleRetryable(publication, step, retryable, now);
            case StepResult.Fatal fatal -> handleFatal(publication, step, fatal, now);
            case StepResult.NeedsAttention needs -> handleNeedsAttention(publication, step, needs, now);
        };
    }

    private StepCommitOutcome handleDone(Publication publication, PublicationStep step, StepResult.Done done,
            String workerId, Instant now) {
        PublicationStep savedStep = steps.save(step.markDone(done.externalRef(), done.state(), now));
        if (done.publicationExternalId() != null || done.permalink() != null) {
            publication = publications.save(
                    publication.recordPublishedRef(done.publicationExternalId(), done.permalink(), now));
        }
        List<PublicationStep> allSteps = new ArrayList<>(steps.findByPublication(publication.ownerId(), publication.id()));
        if (!done.appendedActions().isEmpty()) {
            int nextPosition = allSteps.stream().mapToInt(PublicationStep::position).max().orElse(-1) + 1;
            List<PublicationStep> extra = new ArrayList<>(done.appendedActions().size());
            for (String action : done.appendedActions()) {
                extra.add(PublicationStep.pending(UUID.randomUUID(), publication.id(), nextPosition++, action, now));
            }
            steps.saveAll(extra);
            allSteps.addAll(extra);
            allSteps.sort(Comparator.comparingInt(PublicationStep::position));
        }
        boolean hasRemaining = allSteps.stream().anyMatch(s -> s.status() != PublicationStepStatus.DONE);
        if (hasRemaining) {
            claims.renewLease(publication.id(), workerId, now.plus(schedulerConfig.leaseDuration()));
            return new StepCommitOutcome(true, publication, List.copyOf(allSteps), null, savedStep);
        }

        String finalExternalId = publication.externalId() != null ? publication.externalId() : savedStep.externalRef();
        String finalPermalink = publication.permalink();
        publication = publications.save(publication.published(finalExternalId, finalPermalink, now));
        manualTasks.closeOpenNeedsAttention(publication.ownerId(), publication.id());
        claims.releaseLease(publication.id());
        PublicationStatusChanged event = new PublicationStatusChanged(publication.id(), PublicationStatus.PUBLISHING,
                PublicationStatus.PUBLISHED, now);
        return new StepCommitOutcome(false, publication, List.copyOf(allSteps), event, savedStep);
    }

    private StepCommitOutcome handleWait(Publication publication, PublicationStep step, StepResult.Wait wait,
            Instant now) {
        int nextWaits = step.waitCount() + 1;
        if (nextWaits > schedulerConfig.maxWaits()) {
            String reason = "Exceeded maximum wait cycles (" + schedulerConfig.maxWaits() + ")";
            PublicationStep failed = steps.save(step.markFailed(reason, now));
            publication = publications.save(publication.failed(reason, now));
            claims.releaseLease(publication.id());
            return new StepCommitOutcome(false, publication, List.of(),
                    new PublicationStatusChanged(publication.id(), PublicationStatus.PUBLISHING,
                            PublicationStatus.FAILED, now),
                    failed);
        }
        Instant nextPoll = now.plus(wait.retryAfter());
        PublicationStep waiting = steps.save(step.markWaiting(nextPoll, wait.state(), now));
        claims.releaseLease(publication.id());
        return new StepCommitOutcome(false, publication, List.of(), null, waiting);
    }

    private StepCommitOutcome handleRetryable(Publication publication, PublicationStep step,
            StepResult.Retryable retryable, Instant now) {
        int attemptNumber = step.attempts() + 1;
        if (attemptNumber >= schedulerConfig.maxAttempts()) {
            PublicationStep failed = steps.save(step.markRetryable(retryable.reason(), null, now)
                    .markFailed(retryable.reason(), now));
            publication = publications.save(publication.failed(retryable.reason(), now));
            claims.releaseLease(publication.id());
            return new StepCommitOutcome(false, publication, List.of(),
                    new PublicationStatusChanged(publication.id(), PublicationStatus.PUBLISHING,
                            PublicationStatus.FAILED, now),
                    failed);
        }
        Duration delay = computeBackoff(attemptNumber, retryable.retryAfter());
        PublicationStep waiting = steps.save(step.markRetryable(retryable.reason(), now.plus(delay), now));
        claims.releaseLease(publication.id());
        return new StepCommitOutcome(false, publication, List.of(), null, waiting);
    }

    private StepCommitOutcome handleFatal(Publication publication, PublicationStep step, StepResult.Fatal fatal,
            Instant now) {
        PublicationStep failed = steps.save(step.markFailed(fatal.reason(), fatal.state(), now));
        publication = publications.save(publication.failed(fatal.reason(), now));
        claims.releaseLease(publication.id());
        return new StepCommitOutcome(false, publication, List.of(),
                new PublicationStatusChanged(publication.id(), PublicationStatus.PUBLISHING,
                        PublicationStatus.FAILED, now),
                failed);
    }

    private StepCommitOutcome handleNeedsAttention(Publication publication, PublicationStep step,
            StepResult.NeedsAttention needs, Instant now) {
        PublicationStep stopped = steps.save(step.withError(needs.reason(), now));
        publication = publications.save(publication.needsAttention(needs.reason(), now));
        manualTasks.openNeedsAttention(publication.ownerId(), publication.id(), needs.reason());
        claims.releaseLease(publication.id());
        return new StepCommitOutcome(false, publication, List.of(),
                new PublicationStatusChanged(publication.id(), PublicationStatus.PUBLISHING,
                        PublicationStatus.NEEDS_ATTENTION, now),
                stopped);
    }

    private PreparedRun prepareNeedsAttention(Publication publication, String reason, Instant now,
            List<PublicationStatusChanged> transitions) {
        publication = publications.save(publication.needsAttention(reason, now));
        manualTasks.openNeedsAttention(publication.ownerId(), publication.id(), reason);
        claims.releaseLease(publication.id());
        transitions.add(new PublicationStatusChanged(publication.id(), PublicationStatus.PUBLISHING,
                PublicationStatus.NEEDS_ATTENTION, now));
        return new PreparedRun(null, List.of(), List.copyOf(transitions));
    }

    private Duration computeBackoff(int attemptNumber, Duration retryAfter) {
        Duration maxBackoff = schedulerConfig.maxBackoff();
        Duration base = schedulerConfig.baseBackoff();
        Duration exponential;
        try {
            int shift = Math.min(attemptNumber - 1, 30);
            exponential = base.multipliedBy(1L << shift);
        } catch (ArithmeticException overflow) {
            exponential = maxBackoff;
        }
        Duration capped = exponential.compareTo(maxBackoff) > 0 ? maxBackoff : exponential;
        long cappedMillis = capped.toMillis();
        long jitterBound = cappedMillis / 5;
        long jitterMillis = jitterBound > 0 ? ThreadLocalRandom.current().nextLong(jitterBound + 1) : 0;
        Duration withJitter = capped.plusMillis(jitterMillis);
        Duration delay = withJitter.compareTo(maxBackoff) > 0 ? maxBackoff : withJitter;
        if (retryAfter != null && retryAfter.compareTo(delay) > 0) {
            return retryAfter;
        }
        return delay;
    }

    record PreparedRun(Publication publication, List<PublicationStep> steps,
            List<PublicationStatusChanged> transitions) {
    }

    record StepCommitOutcome(boolean continueNextStep, Publication publication, List<PublicationStep> steps,
            PublicationStatusChanged transition, PublicationStep step) {
    }
}
