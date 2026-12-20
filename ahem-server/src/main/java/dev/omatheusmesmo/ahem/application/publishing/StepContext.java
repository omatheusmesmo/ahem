package dev.omatheusmesmo.ahem.application.publishing;

import java.util.List;
import java.util.Objects;

import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStep;

/**
 * Execution context passed to {@link dev.omatheusmesmo.ahem.application.port.PublisherPort#execute(StepContext)}.
 */
public record StepContext(Publication publication, PublicationStep step, List<PublicationStep> steps,
        ManualTasks manualTasks) {

    public StepContext {
        Objects.requireNonNull(publication, "publication");
        Objects.requireNonNull(step, "step");
        Objects.requireNonNull(manualTasks, "manualTasks");
        steps = List.copyOf(steps);
    }
}
