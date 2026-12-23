package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.security.StepUpRequiredException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

/**
 * Maps a missing or invalid step-up TOTP verification to a 403 problem response.
 */
@Provider
public class StepUpRequiredExceptionMapper extends ExceptionMapperBase<StepUpRequiredException> {

    @Inject
    public StepUpRequiredExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(StepUpRequiredException exception) {
        return ProblemType.STEP_UP_REQUIRED.problem()
                .withDetail(exception.getMessage())
                .build();
    }
}
