package dev.omatheusmesmo.ahem.adapter.in.health;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.HealthCheckResponseBuilder;
import org.eclipse.microprofile.health.Readiness;

import dev.omatheusmesmo.ahem.application.security.proxy.ProxyAssertionSettings;
import dev.omatheusmesmo.ahem.application.security.proxy.ProxySigningKeys;

/**
 * Protected paths are refused while there is no trusted signing key, so the server is not ready then: before the first
 * fetch, and once the last one is older than {@code keys-hard-max-age}. Until then a failed fetch keeps the previous
 * keys and leaves it ready.
 */
@Readiness
@ApplicationScoped
public class ProxyAssertionKeysHealthCheck implements HealthCheck {

    static final String NAME = "Proxy assertion keys";

    private final ProxyAssertionSettings settings;
    private final ProxySigningKeys keys;

    public ProxyAssertionKeysHealthCheck(ProxyAssertionSettings settings, ProxySigningKeys keys) {
        this.settings = settings;
        this.keys = keys;
    }

    @Override
    public HealthCheckResponse call() {
        HealthCheckResponseBuilder response = HealthCheckResponse.named(NAME)
                .withData("enabled", settings.enabled());
        if (!settings.enabled()) {
            return response.up().build();
        }
        if (!keys.loaded()) {
            fetch();
        }
        return response.status(keys.loaded()).build();
    }

    private void fetch() {
        try {
            keys.refresh().get(settings.fetchTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException stillLoading) {
            return;
        }
    }
}
