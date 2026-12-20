package dev.omatheusmesmo.ahem.adapter.in.health;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;

import dev.omatheusmesmo.ahem.application.vault.VaultKeys;

/**
 * Confirms the active vault encryption key is loaded without exposing any key material.
 */
@Readiness
@ApplicationScoped
public class VaultKeyHealthCheck implements HealthCheck {

    static final String NAME = "Vault key";

    private final VaultKeys vaultKeys;

    public VaultKeyHealthCheck(VaultKeys vaultKeys) {
        this.vaultKeys = vaultKeys;
    }

    @Override
    public HealthCheckResponse call() {
        int activeVersion = vaultKeys.activeVersion();
        boolean present = vaultKeys.active() != null;
        HealthCheckResponseBuilder response = HealthCheckResponse.named(NAME)
                .withData("activeVersion", activeVersion)
                .status(present);
        return response.build();
    }
}
