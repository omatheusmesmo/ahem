package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.oauth.OAuthCallbackException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class OAuthCallbackExceptionMapper extends ExceptionMapperBase<OAuthCallbackException> {

    @Inject
    public OAuthCallbackExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(OAuthCallbackException exception) {
        return ProblemType.OAUTH_CALLBACK_FAILED.problem()
                .withDetail(exception.getMessage()).build();
    }
}
