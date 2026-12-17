package io.github.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import io.github.omatheusmesmo.ahem.domain.IllegalStatusTransitionException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

/**
 * The publication is not in a status that allows this change.
 */
@Provider
public class IllegalStatusTransitionExceptionMapper extends ExceptionMapperBase<IllegalStatusTransitionException> {

    @Inject
    public IllegalStatusTransitionExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(IllegalStatusTransitionException exception) {
        return HttpProblem.builder().withStatus(409).withTitle("Conflict").withDetail(exception.getMessage())
                .build();
    }
}
