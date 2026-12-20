package dev.omatheusmesmo.ahem.support;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.MetricsPort;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;

/**
 * Scriptable {@link MetricsPort} for {@link Network#X} in tests.
 */
@ApplicationScoped
@Priority(1)
public class FakeMetricsPort implements MetricsPort {

    private final Map<UUID, Function<Publication, CollectResult>> scripts = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger> calls = new ConcurrentHashMap<>();

    public void reset() {
        scripts.clear();
        calls.clear();
    }

    public void scriptFor(UUID publicationId, Function<Publication, CollectResult> handler) {
        scripts.put(publicationId, handler);
    }

    public void returnValues(UUID publicationId, MetricValues values) {
        scripts.put(publicationId, ignored -> new CollectResult.Collected(values));
    }

    public void returnUnavailable(UUID publicationId, String reason) {
        scripts.put(publicationId, ignored -> new CollectResult.Unavailable(reason));
    }

    public void returnRetryable(UUID publicationId, String reason) {
        scripts.put(publicationId, ignored -> new CollectResult.Retryable(reason));
    }

    public int callsFor(UUID publicationId) {
        AtomicInteger counter = calls.get(publicationId);
        return counter == null ? 0 : counter.get();
    }

    @Override
    public Network network() {
        return Network.X;
    }

    @Override
    public Set<PublicationFormat> formats() {
        return Set.of(PublicationFormat.X_THREAD);
    }

    @Override
    public CollectResult collect(Publication publication) {
        calls.computeIfAbsent(publication.id(), ignored -> new AtomicInteger()).incrementAndGet();
        Function<Publication, CollectResult> handler = scripts.get(publication.id());
        if (handler != null) {
            return handler.apply(publication);
        }
        return new CollectResult.Unavailable("No fake metrics scripted");
    }
}
