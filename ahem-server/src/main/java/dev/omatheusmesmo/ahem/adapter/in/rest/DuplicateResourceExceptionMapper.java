package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.DuplicateResourceException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class DuplicateResourceExceptionMapper extends ExceptionMapperBase<DuplicateResourceException> {

    @Inject
    public DuplicateResourceExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(DuplicateResourceException exception) {
        return ProblemType.DUPLICATE_RESOURCE.problem().withDetail(exception.getMessage())
                .build();
    }
}
