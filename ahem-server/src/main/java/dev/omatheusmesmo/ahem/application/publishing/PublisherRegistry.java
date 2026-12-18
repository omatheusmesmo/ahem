package dev.omatheusmesmo.ahem.application.publishing;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.PublisherPort;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import io.quarkus.arc.All;

/**
 * Resolves {@link PublisherPort} beans at build time without reflection or {@code ServiceLoader}.
 */
@ApplicationScoped
public class PublisherRegistry {

    private final Map<PublisherKey, PublisherPort> byKey;

    public PublisherRegistry(@All List<PublisherPort> publishers, SchedulerConfig config) {
        Map<PublisherKey, PublisherPort> resolved = new HashMap<>();
        for (PublisherPort publisher : publishers) {
            if (publisher instanceof LoopbackPublisher && !config.loopbackPublisherEnabled()) {
                continue;
            }
            for (PublicationFormat format : publisher.formats()) {
                PublisherKey key = new PublisherKey(publisher.network(), format);
                PublisherPort existing = resolved.get(key);
                if (publisher instanceof LoopbackPublisher) {
                    if (config.loopbackPublisherEnabled()) {
                        resolved.put(key, publisher);
                    }
                    continue;
                }
                if (existing instanceof LoopbackPublisher) {
                    continue;
                }
                if (existing == null || publisherPriority(publisher) > publisherPriority(existing)) {
                    resolved.put(key, publisher);
                }
            }
        }
        this.byKey = Map.copyOf(resolved);
    }

    public Optional<PublisherPort> find(Network network, PublicationFormat format) {
        return Optional.ofNullable(byKey.get(new PublisherKey(network, format)));
    }

    private static int publisherPriority(PublisherPort publisher) {
        Priority priority = publisher.getClass().getAnnotation(Priority.class);
        return priority == null ? 0 : priority.value();
    }

    private record PublisherKey(Network network, PublicationFormat format) {
    }
}
