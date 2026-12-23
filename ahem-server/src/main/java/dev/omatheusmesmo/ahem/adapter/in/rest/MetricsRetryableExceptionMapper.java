package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.metrics.MetricsRetryableException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class MetricsRetryableExceptionMapper extends ExceptionMapperBase<MetricsRetryableException> {

    @Inject
    public MetricsRetryableExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(MetricsRetryableException exception) {
        HttpProblem.Builder builder = ProblemType.METRICS_UNAVAILABLE.problem()
                .withDetail(exception.getMessage());
        if (exception.retryAfter() != null && !exception.retryAfter().isNegative()
                && !exception.retryAfter().isZero()) {
            builder.with("retryAfterSeconds", exception.retryAfter().toSeconds());
        }
        return builder.build();
    }
}
