package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.vault.UnknownVaultKeyException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

/**
 * Credentials are still stored under a vault key that was removed from the configuration. The
 * detail names the key version, never key material.
 */
@Provider
public class UnknownVaultKeyExceptionMapper extends ExceptionMapperBase<UnknownVaultKeyException> {

    @Inject
    public UnknownVaultKeyExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(UnknownVaultKeyException exception) {
        return ProblemType.VAULT_KEY_MISSING.problem().withDetail(exception.getMessage())
                .build();
    }
}
