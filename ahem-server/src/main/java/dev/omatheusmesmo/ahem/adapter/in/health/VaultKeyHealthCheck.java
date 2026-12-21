package dev.omatheusmesmo.ahem.adapter.in.health;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;

import dev.omatheusmesmo.ahem.application.port.KeyProvider;

/**
 * Confirms the active vault key provider is ready without exposing any key material.
 */
@Readiness
@ApplicationScoped
public class VaultKeyHealthCheck implements HealthCheck {

    static final String NAME = "Vault key";

    private final KeyProvider keyProvider;

    public VaultKeyHealthCheck(KeyProvider keyProvider) {
        this.keyProvider = keyProvider;
    }

    @Override
    public HealthCheckResponse call() {
        KeyProvider.HealthStatus status = keyProvider.healthCheck();
        HealthCheckResponseBuilder response = HealthCheckResponse.named(NAME)
                .withData("provider", status.provider())
                .status(status.up());
        if (status.activeVersion() != null) {
            response.withData("activeVersion", status.activeVersion());
        }
        if (status.reason() != null && !status.reason().isBlank()) {
            response.withData("reason", status.reason());
        }
        return response.build();
    }
}
