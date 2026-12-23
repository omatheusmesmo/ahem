package dev.omatheusmesmo.ahem.tracing;

import java.util.Collection;
import java.util.Set;

import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SpanExporter;

/**
 * Hands an exporter a copy of each span that holds only what is safe to send away.
 */
final class RedactingSpanExporter implements SpanExporter {

    private final SpanExporter delegate;
    private final Set<String> knownHosts;

    RedactingSpanExporter(SpanExporter delegate, Set<String> knownHosts) {
        this.delegate = delegate;
        this.knownHosts = knownHosts;
    }

    @Override
    public CompletableResultCode export(Collection<SpanData> spans) {
        return delegate.export(spans.stream().<SpanData> map(span -> new RedactedSpan(span, knownHosts)).toList());
    }

    @Override
    public CompletableResultCode flush() {
        return delegate.flush();
    }

    @Override
    public CompletableResultCode shutdown() {
        return delegate.shutdown();
    }
}
