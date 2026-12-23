package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.port.PasswordHashBusyException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

/** Too many password checks are queued, which is not a wrong password. */
@Provider
public class PasswordHashBusyExceptionMapper extends ExceptionMapperBase<PasswordHashBusyException> {

    @Inject
    public PasswordHashBusyExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(PasswordHashBusyException exception) {
        return ProblemType.PASSWORD_CHECK_BUSY.problem().withHeader("Retry-After", 5)
                .withDetail("The server is busy checking other passwords. Try again in a few seconds.").build();
    }
}
