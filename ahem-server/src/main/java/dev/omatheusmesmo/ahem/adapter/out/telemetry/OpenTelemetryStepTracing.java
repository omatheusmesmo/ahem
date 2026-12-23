package dev.omatheusmesmo.ahem.adapter.out.telemetry;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.port.StepTracing;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;

/**
 * One span per publishing step. While tracing is off the tracer makes nothing, and no context is set, so that the log
 * gets no empty trace id.
 */
@ApplicationScoped
public class OpenTelemetryStepTracing implements StepTracing {

    private static final String FAILED = "FAILED";
    private static final StepTrace NOT_TRACED = new StepTrace() {
        @Override
        public void outcome(String outcome) {
        }

        @Override
        public void close() {
        }
    };

    private final Tracer tracer;

    public OpenTelemetryStepTracing(OpenTelemetry openTelemetry) {
        this.tracer = openTelemetry.getTracer("dev.omatheusmesmo.ahem.publishing");
    }

    @Override
    public StepTrace start(Publication publication, PublicationStep step) {
        Span span = tracer.spanBuilder("publication.step " + step.action())
                .setAttribute("ahem.publication.id", publication.id().toString())
                .setAttribute("ahem.account.id", publication.accountId().toString())
                .setAttribute("ahem.network", publication.network().name())
                .setAttribute("ahem.publication.step", step.action())
                .setAttribute("ahem.publication.step.position", step.position())
                .setAttribute("ahem.publication.step.attempt", step.attempts() + 1)
                .startSpan();
        if (!span.getSpanContext().isValid()) {
            return NOT_TRACED;
        }
        return new Traced(span, span.makeCurrent());
    }

    private record Traced(Span span, Scope scope) implements StepTrace {

        @Override
        public void outcome(String outcome) {
            span.setAttribute("ahem.publication.step.outcome", outcome);
            if (FAILED.equals(outcome)) {
                span.setStatus(StatusCode.ERROR);
            }
        }

        @Override
        public void close() {
            scope.close();
            span.end();
        }
    }
}
