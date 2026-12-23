package dev.omatheusmesmo.ahem.adapter.out.telemetry;

import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.context.propagation.TextMapSetter;

/**
 * Extracts the trace context of a request, without the vendor state of the caller, and injects nothing.
 */
record InboundOnlyPropagator(TextMapPropagator delegate) implements TextMapPropagator {

    private static final String TRACE_STATE = "tracestate";

    @Override
    public Collection<String> fields() {
        return delegate.fields();
    }

    @Override
    public <C> void inject(Context context, C carrier, TextMapSetter<C> setter) {
    }

    @Override
    public <C> Context extract(Context context, C carrier, TextMapGetter<C> getter) {
        return delegate.extract(context, carrier, new WithoutTraceState<>(getter));
    }

    private record WithoutTraceState<C>(TextMapGetter<C> getter) implements TextMapGetter<C> {

        @Override
        public Iterable<String> keys(C carrier) {
            return getter.keys(carrier);
        }

        @Override
        public String get(C carrier, String key) {
            return TRACE_STATE.equalsIgnoreCase(key) ? null : getter.get(carrier, key);
        }

        @Override
        public Iterator<String> getAll(C carrier, String key) {
            return TRACE_STATE.equalsIgnoreCase(key) ? Collections.emptyIterator() : getter.getAll(carrier, key);
        }
    }
}
