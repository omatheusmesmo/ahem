package dev.omatheusmesmo.ahem.application.publishing;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;

import org.jboss.logging.Logger;
import org.jboss.logging.MDC;

import dev.omatheusmesmo.ahem.application.media.ImageTranscodingUnavailableException;
import dev.omatheusmesmo.ahem.application.port.PublisherPort;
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

    static final String MDC_PUBLICATION_ID = "publicationId";
    static final String MDC_NETWORK = "network";
    static final String MDC_STEP_POSITION = "stepPosition";

    private static final Logger LOG = Logger.getLogger(PublicationStepExecutor.class);

    private final OwnerScope ownerScope;

    private final PublicationStepTransactions transactions;
    private final PublisherRegistry publishers;
    private final NetworkResilience resilience;
    private final Event<PublicationStatusChanged> statusChangedEvent;
    private final ManualTasks manualTasks;
    private final Clock clock;

    PublicationStepExecutor(PublicationStepTransactions transactions, PublisherRegistry publishers,
            NetworkResilience resilience, Event<PublicationStatusChanged> statusChangedEvent,
            ManualTasks manualTasks, Clock clock,
            OwnerScope ownerScope) {
        this.ownerScope = ownerScope;
        this.transactions = transactions;
        this.publishers = publishers;
        this.resilience = resilience;
        this.statusChangedEvent = statusChangedEvent;
        this.manualTasks = manualTasks;
        this.clock = clock;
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
                LOG.infof("Graceful shutdown requested; released lease for publication %s", publicationId);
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

            StepCommitOutcome outcome;
            MDC.put(MDC_PUBLICATION_ID, publicationId.toString());
            MDC.put(MDC_NETWORK, publication.network().name());
            MDC.put(MDC_STEP_POSITION, String.valueOf(inProgress.position()));
            try {
                StepResult result = executeGuarded(publisher, publication, inProgress, steps);
                outcome = transactions.commitOutcome(publicationId, inProgress, result, workerId);
            } finally {
                MDC.remove(MDC_STEP_POSITION);
                MDC.remove(MDC_NETWORK);
                MDC.remove(MDC_PUBLICATION_ID);
            }
            if (outcome.transition() != null) {
                statusChangedEvent.fire(outcome.transition());
            }
            if (!outcome.continueNextStep()) {
                return;
            }
            if (shuttingDown.getAsBoolean()) {
                transactions.releaseLease(publicationId);
                LOG.infof("Graceful shutdown requested after step %d; released lease for publication %s",
                        inProgress.position(), publicationId);
                return;
            }
            publication = outcome.publication();
            steps = outcome.steps();
        }
    }

    private StepResult executeGuarded(PublisherPort publisher, Publication publication, PublicationStep inProgress,
            List<PublicationStep> steps) {
        try {
            LOG.infof("Executing step %s", inProgress.action());
            StepResult result = resilience.execute(publication.ownerId(), publication.network(),
                    inProgress.action(),
                    () -> publisher.execute(new StepContext(publication, inProgress, steps, manualTasks)));
            LOG.infof("Finished step %s with outcome %s", inProgress.action(), result.getClass().getSimpleName());
            return result;
        } catch (ImageTranscodingUnavailableException unavailable) {
            return new StepResult.NeedsAttention(unavailable.getMessage());
        } catch (KeyProviderUnavailableException unavailable) {
            LOG.warnf(unavailable, "Vault key provider unavailable during step %s for publication %s",
                    inProgress.action(), publication.id());
            return new StepResult.Retryable(unavailable.getMessage());
        } catch (RuntimeException failure) {
            LOG.warnf(failure, "Unexpected exception executing step %s for publication %s", inProgress.action(),
                    publication.id());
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
