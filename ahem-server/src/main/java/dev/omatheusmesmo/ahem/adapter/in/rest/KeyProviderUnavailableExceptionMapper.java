package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderUnavailableException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

/**
 * The configured vault key provider cannot currently be reached. Returns 503 Service Unavailable
 * without exposing any key material or credentials.
 */
@Provider
public class KeyProviderUnavailableExceptionMapper extends ExceptionMapperBase<KeyProviderUnavailableException> {

    @Inject
    public KeyProviderUnavailableExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(KeyProviderUnavailableException exception) {
        return ProblemType.KEY_PROVIDER_UNAVAILABLE.problem()
                .withDetail(exception.getMessage())
                .build();
    }
}
