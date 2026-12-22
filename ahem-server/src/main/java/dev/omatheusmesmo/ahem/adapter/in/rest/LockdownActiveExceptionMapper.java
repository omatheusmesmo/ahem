package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.net.URI;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.application.security.LockdownActiveException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

/**
 * Maps a publishing request made during a lock down to a 409 problem response that names the lock down.
 */
@Provider
public class LockdownActiveExceptionMapper extends ExceptionMapperBase<LockdownActiveException> {

    private static final URI PROBLEM_TYPE = URI.create("urn:ahem:problem:lockdown-active");

    @Inject
    public LockdownActiveExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(LockdownActiveException exception) {
        return HttpProblem.builder()
                .withType(PROBLEM_TYPE)
                .withStatus(409)
                .withTitle("Lock down in effect")
                .withDetail(exception.getMessage())
                .build();
    }
}
