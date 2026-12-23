package dev.omatheusmesmo.ahem.adapter.out.telemetry;

import jakarta.inject.Singleton;

import io.opentelemetry.context.propagation.TextMapPropagator;
import io.quarkus.opentelemetry.runtime.propagation.TextMapPropagatorCustomizer;

/**
 * The server joins the trace of its caller ({@code ahem-mcp}) and sends none on: every service it calls belongs to
 * somebody else, a network or a webhook.
 */
@Singleton
public class InboundOnlyPropagation implements TextMapPropagatorCustomizer {

    @Override
    public TextMapPropagator customize(TextMapPropagatorCustomizer.Context context) {
        return new InboundOnlyPropagator(context.propagator());
    }
}
