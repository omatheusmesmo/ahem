package dev.omatheusmesmo.ahem.tracing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;

class RedactingSpanExporterTest {

    private static final String SECRET = "s3cr3t-value";

    @Test
    void keepsOnlyListedAttributes() {
        SpanData span = export(SpanKind.SERVER, started -> {
            started.setAttribute("url.path", "/public/media/" + SECRET + "/a.jpg");
            started.setAttribute("url.query", "code=" + SECRET);
            started.setAttribute("url.full", "https://graph.example/me?access_token=" + SECRET);
            started.setAttribute("http.request.header.authorization", "Bearer " + SECRET);
            started.setAttribute("server.address", "known.example");
            started.setAttribute("client.address", "203.0.113.9");
            started.setAttribute("something.new", SECRET);
            started.setAttribute("http.route", "/public/media/{token}/{filename}");
        });

        assertEquals(Attributes.of(AttributeKey.stringKey("http.route"), "/public/media/{token}/{filename}"),
                span.getAttributes());
        assertEquals(1, span.getTotalAttributeCount());
    }

    @Test
    void namesTheHostOfAClientSpanOnlyWhenItIsConfigured() {
        AttributeKey<String> host = AttributeKey.stringKey("server.address");

        SpanData known = export(SpanKind.CLIENT, started -> started.setAttribute("server.address", "known.example"));
        SpanData unknown = export(SpanKind.CLIENT,
                started -> started.setAttribute("server.address", SECRET + ".hooks.example"));

        assertEquals("known.example", known.getAttributes().get(host));
        assertNull(unknown.getAttributes().get(host));
    }

    @Test
    void leavesOutExceptionMessagesStatusDescriptionsAndOtherEvents() {
        SpanData span = export(SpanKind.INTERNAL, started -> {
            started.recordException(new IllegalStateException(SECRET));
            started.addEvent(SECRET);
            started.setStatus(StatusCode.ERROR, SECRET);
        });

        assertEquals(1, span.getEvents().size());
        assertEquals(Attributes.of(AttributeKey.stringKey("exception.type"), IllegalStateException.class.getName()),
                span.getEvents().getFirst().getAttributes());
        assertEquals(StatusCode.ERROR, span.getStatus().getStatusCode());
        assertFalse(span.getStatus().getDescription().contains(SECRET));
    }

    @Test
    void dropsTheTraceStateOfTheCaller() {
        SpanContext caller = SpanContext.createFromRemoteParent("0af7651916cd43dd8448eb211c80319c",
                "b7ad6b7169203331", TraceFlags.getSampled(), TraceState.builder().put("vendor", SECRET).build());

        SpanData span = export(Context.root().with(Span.wrap(caller)), SpanKind.SERVER, started -> {
        });

        assertTrue(span.getSpanContext().getTraceState().isEmpty());
        assertTrue(span.getParentSpanContext().getTraceState().isEmpty());
        assertEquals("0af7651916cd43dd8448eb211c80319c", span.getTraceId());
    }

    private static SpanData export(SpanKind kind, Consumer<Span> work) {
        return export(Context.root(), kind, work);
    }

    private static SpanData export(Context parent, SpanKind kind, Consumer<Span> work) {
        Collected collected = new Collected();
        try (SdkTracerProvider provider = SdkTracerProvider.builder()
                .addSpanProcessor(SimpleSpanProcessor.create(
                        new RedactingSpanExporter(collected, Set.of("known.example"))))
                .build()) {
            Span span = provider.get("test").spanBuilder("work").setParent(parent).setSpanKind(kind).startSpan();
            work.accept(span);
            span.end();
        }
        return collected.spans.getFirst();
    }

    private static final class Collected implements SpanExporter {

        private final List<SpanData> spans = new ArrayList<>();

        @Override
        public CompletableResultCode export(Collection<SpanData> exported) {
            spans.addAll(exported);
            return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode flush() {
            return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode shutdown() {
            return CompletableResultCode.ofSuccess();
        }
    }
}
