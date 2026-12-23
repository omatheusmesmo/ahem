package dev.omatheusmesmo.ahem.application.port;

import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStep;

/**
 * Marks one publishing step as a unit of work in a trace.
 */
public interface StepTracing {

    StepTrace start(Publication publication, PublicationStep step);

    interface StepTrace extends AutoCloseable {

        void outcome(String outcome);

        @Override
        void close();
    }
}
