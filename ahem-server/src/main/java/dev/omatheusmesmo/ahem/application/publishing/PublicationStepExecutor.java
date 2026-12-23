package dev.omatheusmesmo.ahem.application.publishing;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.logging.LogText;
import dev.omatheusmesmo.ahem.application.media.ImageTranscodingUnavailableException;
import dev.omatheusmesmo.ahem.application.oauth.TokenRefreshDeferredException;
import dev.omatheusmesmo.ahem.application.oauth.TokenRefusedException;
import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.application.port.StepTracing;
import dev.omatheusmesmo.ahem.application.publishing.PublicationStepTransactions.PreparedRun;
import dev.omatheusmesmo.ahem.application.publishing.PublicationStepTransactions.StepCommitOutcome;
import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderUnavailableException;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;

/**
 * Executes all due steps for one claimed {@link Publication} sequentially outside database
 * transactions, persisting state before and after each remote call.
 */
@ApplicationScoped
public class PublicationStepExecutor {

    private static final Logger LOG = Logger.getLogger(PublicationStepExecutor.class);

    private final OwnerScope ownerScope;

    private final PublicationStepTransactions transactions;
    private final PublisherRegistry publishers;
    private final NetworkResilience resilience;
    private final Event<PublicationStatusChanged> statusChangedEvent;
    private final ManualTasks manualTasks;
    private final Clock clock;
    private final StepTracing tracing;

    PublicationStepExecutor(PublicationStepTransactions transactions, PublisherRegistry publishers,
            NetworkResilience resilience, Event<PublicationStatusChanged> statusChangedEvent,
            ManualTasks manualTasks, Clock clock, StepTracing tracing,
            OwnerScope ownerScope) {
        this.ownerScope = ownerScope;
        this.transactions = transactions;
        this.publishers = publishers;
        this.resilience = resilience;
        this.statusChangedEvent = statusChangedEvent;
        this.manualTasks = manualTasks;
        this.clock = clock;
        this.tracing = tracing;
    }

    public void execute(UUID publicationId, String workerId) {
        execute(publicationId, workerId, () -> false);
    }

    public void execute(UUID publicationId, String workerId, BooleanSupplier shuttingDown) {
        transactions.ownerOf(publicationId).ifPresent(owner -> ownerScope.actingAs(owner, () -> {
            run(publicationId, workerId, shuttingDown);
            return null;
        }));
    }

    private void run(UUID publicationId, String workerId, BooleanSupplier shuttingDown) {
        PreparedRun prepared = transactions.prepare(publicationId, workerId);
        fireAll(prepared.transitions());

        Publication publication = prepared.publication();
        if (publication == null) {
            return;
        }
        Optional<PublisherPort> foundPublisher = publishers.find(publication.network(), publication.format());
        if (foundPublisher.isEmpty()) {
            transactions.releaseLease(publicationId);
            return;
        }
        PublisherPort publisher = foundPublisher.get();
        List<PublicationStep> steps = prepared.steps();

        while (true) {
            if (shuttingDown.getAsBoolean()) {
                transactions.releaseLease(publicationId);
                logLeaseReleased(publicationId);
                return;
            }
            Optional<PublicationStep> next = findNextExecutable(steps);
            if (next.isEmpty()) {
                transactions.releaseLease(publicationId);
                return;
            }
            PublicationStep step = next.get();
            Instant now = clock.instant();
            if (step.nextAttemptAt() != null && step.nextAttemptAt().isAfter(now)) {
                transactions.releaseLease(publicationId);
                return;
            }

            Optional<PublicationStep> started = transactions.markStepInProgress(publicationId, step, workerId);
            if (started.isEmpty()) {
                return;
            }
            PublicationStep inProgress = started.get();

            StepCommitOutcome outcome = runStep(publisher, publication, inProgress, steps, workerId);
            if (outcome.transition() != null) {
                statusChangedEvent.fire(outcome.transition());
            }
            if (!outcome.continueNextStep()) {
                return;
            }
            if (shuttingDown.getAsBoolean()) {
                transactions.releaseLease(publicationId);
                logLeaseReleased(publicationId);
                return;
            }
            publication = outcome.publication();
            steps = outcome.steps();
        }
    }

    private StepCommitOutcome runStep(PublisherPort publisher, Publication publication, PublicationStep step,
            List<PublicationStep> steps, String workerId) {
        LogFields fields = LogFields.of(LogField.PUBLICATION_ID, publication.id())
                .and(LogField.ACCOUNT_ID, publication.accountId())
                .and(LogField.OWNER_ID, publication.ownerId())
                .and(LogField.NETWORK, publication.network())
                .and(LogField.STEP, step.action())
                .and(LogField.STEP_POSITION, step.position())
                .and(LogField.ATTEMPT, step.attempts() + 1);
        return fields.call(() -> {
            try (StepTracing.StepTrace trace = tracing.start(publication, step)) {
                LogFields.event("publication.step_started").log(LOG, Level.DEBUG, "publication step started");
                long startNanos = System.nanoTime();
                StepResult result = executeGuarded(publisher, publication, step, steps);
                long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
                StepCommitOutcome committed = transactions.commitOutcome(publication.id(), step, result, workerId);
                trace.outcome(logOutcome(result, committed.step(), durationMs));
                return committed;
            }
        });
    }

    private static String logOutcome(StepResult result, PublicationStep step, long durationMs) {
        String outcome = step.status() == PublicationStepStatus.FAILED ? "FAILED" : switch (result) {
            case StepResult.Done done -> "DONE";
            case StepResult.Wait wait -> "WAITING";
            case StepResult.Retryable retryable -> "RETRYABLE";
            case StepResult.NeedsAttention needs -> "NEEDS_ATTENTION";
            case StepResult.Fatal fatal -> "FAILED";
        };
        Level level = switch (outcome) {
            case "FAILED" -> Level.ERROR;
            case "RETRYABLE", "NEEDS_ATTENTION" -> Level.WARN;
            default -> Level.INFO;
        };
        LogFields.event("publication.step")
                .and(LogField.OUTCOME, outcome)
                .and(LogField.DURATION_MS, durationMs)
                .and(LogField.NEXT_ATTEMPT_AT, step.nextAttemptAt())
                .and(LogField.REASON, level == Level.INFO ? null : LogText.freeText(step.lastError()))
                .log(LOG, level, "publication step finished");
        return outcome;
    }

    private static void logLeaseReleased(UUID publicationId) {
        LogFields.event("publication.released")
                .and(LogField.PUBLICATION_ID, publicationId)
                .and(LogField.REASON, "shutdown")
                .log(LOG, Level.INFO, "publication released");
    }

    private StepResult executeGuarded(PublisherPort publisher, Publication publication, PublicationStep inProgress,
            List<PublicationStep> steps) {
        try {
            return resilience.execute(publication.ownerId(), publication.network(), inProgress.action(),
                    () -> publisher.execute(new StepContext(publication, inProgress, steps, manualTasks)));
        } catch (ImageTranscodingUnavailableException unavailable) {
            return new StepResult.NeedsAttention(unavailable.getMessage());
        } catch (TokenRefusedException refused) {
            return new StepResult.NeedsAttention(refused.getMessage());
        } catch (TokenRefreshDeferredException deferred) {
            return new StepResult.Retryable(deferred.getMessage(), deferred.retryAfter());
        } catch (KeyProviderUnavailableException unavailable) {
            return new StepResult.Retryable(unavailable.getMessage());
        } catch (RuntimeException failure) {
            LogFields.event("publication.step_exception")
                    .log(LOG, Level.WARN, "unexpected exception in a publication step", failure);
            String message = failure.getMessage() != null ? failure.getMessage()
                    : failure.getClass().getSimpleName();
            return new StepResult.Retryable(message);
        }
    }

    private Optional<PublicationStep> findNextExecutable(List<PublicationStep> steps) {
        return steps.stream().filter(step -> step.status() != PublicationStepStatus.DONE).findFirst();
    }

    private void fireAll(List<PublicationStatusChanged> events) {
        for (PublicationStatusChanged event : events) {
            statusChangedEvent.fire(event);
        }
    }
}
