package dev.omatheusmesmo.ahem.support;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import dev.omatheusmesmo.ahem.application.publishing.PublicationStatusChanged;

/**
 * Records {@link PublicationStatusChanged} CDI events fired after commit during tests.
 */
@ApplicationScoped
public class StatusChangeRecorder {

    private final List<PublicationStatusChanged> events = Collections.synchronizedList(new ArrayList<>());

    void onStatusChanged(@Observes PublicationStatusChanged event) {
        events.add(event);
    }

    public void reset() {
        events.clear();
    }

    public List<PublicationStatusChanged> forPublication(UUID publicationId) {
        synchronized (events) {
            return events.stream().filter(event -> event.publicationId().equals(publicationId)).toList();
        }
    }
}
