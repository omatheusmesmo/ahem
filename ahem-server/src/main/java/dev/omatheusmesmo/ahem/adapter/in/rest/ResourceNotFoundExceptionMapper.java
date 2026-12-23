package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class ResourceNotFoundExceptionMapper extends ExceptionMapperBase<ResourceNotFoundException> {

    @Inject
    public ResourceNotFoundExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(ResourceNotFoundException exception) {
        return ProblemType.RESOURCE_NOT_FOUND.problem().withDetail(exception.getMessage())
                .build();
    }
}
