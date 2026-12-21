package dev.omatheusmesmo.ahem.application.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;

import io.quarkus.runtime.StartupEvent;

/**
 * Gives a fresh installation its first API key, taken from the configuration, so that the other keys
 * can be created through the API.
 */
@ApplicationScoped
public class ApiKeyBootstrap {

    private static final Logger LOG = Logger.getLogger(ApiKeyBootstrap.class);

    private final ApiKeyService apiKeys;
    private final BootstrapConfig config;

    public ApiKeyBootstrap(ApiKeyService apiKeys, BootstrapConfig config) {
        this.apiKeys = apiKeys;
        this.config = config;
    }

    void onStart(@Observes StartupEvent started) {
        config.apiKey().filter(secret -> !secret.isBlank()).ifPresent(secret -> {
            if (apiKeys.registerBootstrapKey(secret)) {
                LOG.info("Registered the bootstrap API key with the admin role");
            }
        });
        if (apiKeys.bootstrapKeyLingers()) {
            LOG.warn(BootstrapKeyPolicy.WARNING);
        }
    }
}
