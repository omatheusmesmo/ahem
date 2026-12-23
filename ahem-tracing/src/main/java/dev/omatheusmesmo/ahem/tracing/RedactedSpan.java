package dev.omatheusmesmo.ahem.tracing;

import java.util.List;
import java.util.Set;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.sdk.trace.data.DelegatingSpanData;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.LinkData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;

/**
 * A span reduced to an allow list. Anything an instrumentation adds is dropped until it is listed here: addresses with
 * their path and query, headers, exception messages and stack traces, status descriptions and trace state.
 */
final class RedactedSpan extends DelegatingSpanData {

    private static final Set<String> ALLOWED = Set.of(
            "http.request.method", "http.response.status_code", "http.route", "http.request.body.size",
            "http.response.body.size", "url.scheme", "network.protocol.version", "error.type",
            "ahem.publication.id", "ahem.account.id", "ahem.network", "ahem.publication.step",
            "ahem.publication.step.position", "ahem.publication.step.attempt", "ahem.publication.step.outcome");
    private static final String HOST = "server.address";
    private static final String PORT = "server.port";
    private static final String EXCEPTION_EVENT = "exception";
    private static final String EXCEPTION_TYPE = "exception.type";

    private final Attributes attributes;
    private final List<EventData> events;
    private final List<LinkData> links;
    private final StatusData status;
    private final SpanContext context;
    private final SpanContext parent;

    RedactedSpan(SpanData span, Set<String> knownHosts) {
        super(span);
        this.attributes = allowed(span, knownHosts);
        this.events = span.getEvents().stream()
                .filter(event -> EXCEPTION_EVENT.equals(event.getName()))
                .map(event -> EventData.create(event.getEpochNanos(), EXCEPTION_EVENT,
                        only(event.getAttributes(), Set.of(EXCEPTION_TYPE))))
                .toList();
        this.links = span.getLinks().stream()
                .map(link -> LinkData.create(withoutState(link.getSpanContext())))
                .toList();
        this.status = StatusData.create(span.getStatus().getStatusCode(), "");
        this.context = withoutState(span.getSpanContext());
        this.parent = withoutState(span.getParentSpanContext());
    }

    @Override
    public Attributes getAttributes() {
        return attributes;
    }

    @Override
    public int getTotalAttributeCount() {
        return attributes.size();
    }

    @Override
    public List<EventData> getEvents() {
        return events;
    }

    @Override
    public int getTotalRecordedEvents() {
        return events.size();
    }

    @Override
    public List<LinkData> getLinks() {
        return links;
    }

    @Override
    public int getTotalRecordedLinks() {
        return links.size();
    }

    @Override
    public StatusData getStatus() {
        return status;
    }

    @Override
    public SpanContext getSpanContext() {
        return context;
    }

    @Override
    public SpanContext getParentSpanContext() {
        return parent;
    }

    private static Attributes allowed(SpanData span, Set<String> knownHosts) {
        String host = span.getAttributes().get(AttributeKey.stringKey(HOST));
        boolean namesKnownHost = span.getKind() == SpanKind.CLIENT && host != null && knownHosts.contains(host);
        AttributesBuilder kept = only(span.getAttributes(), ALLOWED).toBuilder();
        if (namesKnownHost) {
            kept.putAll(only(span.getAttributes(), Set.of(HOST, PORT)));
        }
        return kept.build();
    }

    private static Attributes only(Attributes source, Set<String> names) {
        AttributesBuilder kept = source.toBuilder();
        kept.removeIf(key -> !names.contains(key.getKey()));
        return kept.build();
    }

    private static SpanContext withoutState(SpanContext original) {
        if (original.getTraceState().isEmpty()) {
            return original;
        }
        return original.isRemote()
                ? SpanContext.createFromRemoteParent(original.getTraceId(), original.getSpanId(),
                        original.getTraceFlags(), TraceState.getDefault())
                : SpanContext.create(original.getTraceId(), original.getSpanId(), original.getTraceFlags(),
                        TraceState.getDefault());
    }
}
