package dev.omatheusmesmo.ahem.adapter.in.health;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;

import dev.omatheusmesmo.ahem.application.security.ApiKeyService;
import dev.omatheusmesmo.ahem.application.security.BootstrapKeyPolicy;

/**
 * Warns while the bootstrap API key is still active next to other keys. It reports {@code UP} with a warning, so it
 * never takes the instance out of rotation.
 */
@Readiness
@ApplicationScoped
public class BootstrapKeyHealthCheck implements HealthCheck {

    static final String NAME = "Bootstrap API key";

    private final ApiKeyService apiKeys;

    public BootstrapKeyHealthCheck(ApiKeyService apiKeys) {
        this.apiKeys = apiKeys;
    }

    @Override
    public HealthCheckResponse call() {
        HealthCheckResponseBuilder response = HealthCheckResponse.named(NAME);
        if (apiKeys.bootstrapKeyLingers()) {
            response.withData("warning", BootstrapKeyPolicy.WARNING);
        }
        return response.up().build();
    }
}
