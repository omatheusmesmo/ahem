package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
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
        return ProblemType.CONCURRENT_UPDATE.problem().withDetail(exception.getMessage())
                .build();
    }
}
