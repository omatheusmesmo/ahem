package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.oauth.OAuthProviderException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class OAuthProviderExceptionMapper extends ExceptionMapperBase<OAuthProviderException> {

    @Inject
    public OAuthProviderExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(OAuthProviderException exception) {
        return ProblemType.OAUTH_PROVIDER_ERROR.problem()
                .withDetail(exception.getMessage()).build();
    }
}
