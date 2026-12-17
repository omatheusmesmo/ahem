package dev.omatheusmesmo.ahem.application.publishing;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
                if (existing == null || existing instanceof LoopbackPublisher) {
                    resolved.put(key, publisher);
                }
            }
        }
        this.byKey = Map.copyOf(resolved);
    }

    public Optional<PublisherPort> find(Network network, PublicationFormat format) {
        return Optional.ofNullable(byKey.get(new PublisherKey(network, format)));
    }

    private record PublisherKey(Network network, PublicationFormat format) {
    }
}
