package dev.omatheusmesmo.ahem.application.media;

import java.time.Clock;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.runtime.Startup;

/**
 * Remembers which publications had a file requested through {@code /public/media/}. The record is kept in memory,
 * per instance, for at most {@value #MAX_ENTRIES} publications. It only answers "never requested" for a time
 * since which it is complete, so after a restart or an eviction the answer is no rather than a wrong yes.
 */
@Startup
@ApplicationScoped
public class PublicMediaRequests {

    static final int MAX_ENTRIES = 512;

    private final Clock clock;
    private final Map<UUID, Instant> lastServed = new LinkedHashMap<>(16, 0.75f, true);
    private Instant completeSince;

    public PublicMediaRequests(Clock clock) {
        this.clock = clock;
        this.completeSince = clock.instant();
    }

    public synchronized void served(UUID publicationId) {
        lastServed.put(publicationId, clock.instant());
        if (lastServed.size() > MAX_ENTRIES) {
            Iterator<Instant> eldest = lastServed.values().iterator();
            Instant evicted = eldest.next();
            eldest.remove();
            if (evicted.isAfter(completeSince)) {
                completeSince = evicted;
            }
        }
    }

    public synchronized boolean neverRequested(UUID publicationId, Instant since) {
        return !completeSince.isAfter(since) && !lastServed.containsKey(publicationId);
    }
}
