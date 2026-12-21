package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.net.URI;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.application.security.StepUpRequiredException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

/**
 * Maps a missing or invalid step-up TOTP verification to a 403 problem response.
 */
@Provider
public class StepUpRequiredExceptionMapper extends ExceptionMapperBase<StepUpRequiredException> {

    private static final URI PROBLEM_TYPE = URI.create("urn:ahem:problem:step-up-required");

    @Inject
    public StepUpRequiredExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(StepUpRequiredException exception) {
        return HttpProblem.builder()
                .withType(PROBLEM_TYPE)
                .withStatus(403)
                .withTitle("Step-up authentication required")
                .withDetail(exception.getMessage())
                .build();
    }
}
