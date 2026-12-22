package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.application.limits.LimitExceededException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class LimitExceededExceptionMapper extends ExceptionMapperBase<LimitExceededException> {

    @Inject
    public LimitExceededExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(LimitExceededException exception) {
        String title = exception.status() == LimitExceededException.CONFLICT
                ? Response.Status.CONFLICT.getReasonPhrase()
                : "Content Too Large";
        return HttpProblem.builder().withStatus(exception.status()).withTitle(title)
                .withDetail(exception.getMessage()).build();
    }
}
