package io.github.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import io.github.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

/**
 * Someone else changed the same record. Read it again and retry.
 */
@Provider
public class ConcurrentUpdateExceptionMapper extends ExceptionMapperBase<ConcurrentUpdateException> {

    @Inject
    public ConcurrentUpdateExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(ConcurrentUpdateException exception) {
        return HttpProblem.builder().withStatus(409).withTitle("Conflict").withDetail(exception.getMessage())
                .build();
    }
}
