package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.application.security.UserDeletionRefusedException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class UserDeletionRefusedExceptionMapper extends ExceptionMapperBase<UserDeletionRefusedException> {

    @Inject
    public UserDeletionRefusedExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(UserDeletionRefusedException exception) {
        return HttpProblem.builder().withStatus(409).withTitle("Conflict").withDetail(exception.getMessage())
                .build();
    }
}
