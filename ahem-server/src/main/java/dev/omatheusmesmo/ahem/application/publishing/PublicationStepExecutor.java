package dev.omatheusmesmo.ahem.application.publishing;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.media.ImageTranscodingUnavailableException;
import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.application.publishing.PublicationStepTransactions.PreparedRun;
import dev.omatheusmesmo.ahem.application.publishing.PublicationStepTransactions.StepCommitOutcome;
import dev.omatheusmesmo.ahem.application.task.ManualTasks;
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

    private final PublicationStepTransactions transactions;
    private final PublisherRegistry publishers;
    private final Event<PublicationStatusChanged> statusChangedEvent;
    private final ManualTasks manualTasks;
    private final Clock clock;

    PublicationStepExecutor(PublicationStepTransactions transactions, PublisherRegistry publishers,
            Event<PublicationStatusChanged> statusChangedEvent, ManualTasks manualTasks, Clock clock) {
        this.transactions = transactions;
        this.publishers = publishers;
        this.statusChangedEvent = statusChangedEvent;
        this.manualTasks = manualTasks;
        this.clock = clock;
    }

    public void execute(UUID publicationId, String workerId) {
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

            StepResult result;
            try {
                result = publisher.execute(new StepContext(publication, inProgress, steps, manualTasks));
            } catch (ImageTranscodingUnavailableException unavailable) {
                result = new StepResult.NeedsAttention(unavailable.getMessage());
            } catch (RuntimeException failure) {
                LOG.warnf(failure, "Unexpected exception executing step %s for publication %s", inProgress.action(),
                        publicationId);
                String message = failure.getMessage() != null ? failure.getMessage()
                        : failure.getClass().getSimpleName();
                result = new StepResult.Retryable(message);
            }

            StepCommitOutcome outcome = transactions.commitOutcome(publicationId, inProgress, result, workerId);
            if (outcome.transition() != null) {
                statusChangedEvent.fire(outcome.transition());
            }
            if (!outcome.continueNextStep()) {
                return;
            }
            publication = outcome.publication();
            steps = outcome.steps();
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
