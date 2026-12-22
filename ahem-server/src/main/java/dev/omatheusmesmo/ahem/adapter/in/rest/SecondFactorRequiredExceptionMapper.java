package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.net.URI;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.application.security.SecondFactorRequiredException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

/**
 * Maps an action that needs an enrolled second factor to a 403 problem response.
 */
@Provider
public class SecondFactorRequiredExceptionMapper extends ExceptionMapperBase<SecondFactorRequiredException> {

    private static final URI PROBLEM_TYPE = URI.create("urn:ahem:problem:second-factor-required");

    @Inject
    public SecondFactorRequiredExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(SecondFactorRequiredException exception) {
        return HttpProblem.builder()
                .withType(PROBLEM_TYPE)
                .withStatus(403)
                .withTitle("Second factor required")
                .withDetail(exception.getMessage())
                .build();
    }
}
