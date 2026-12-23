package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.security.SecondFactorRequiredException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

/**
 * Maps an action that needs an enrolled second factor to a 403 problem response.
 */
@Provider
public class SecondFactorRequiredExceptionMapper extends ExceptionMapperBase<SecondFactorRequiredException> {

    @Inject
    public SecondFactorRequiredExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(SecondFactorRequiredException exception) {
        return ProblemType.SECOND_FACTOR_REQUIRED.problem()
                .withDetail(exception.getMessage())
                .build();
    }
}
