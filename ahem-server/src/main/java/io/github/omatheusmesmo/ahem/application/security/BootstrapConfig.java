package io.github.omatheusmesmo.ahem.application.security;

import java.util.Optional;

import io.smallrye.config.ConfigMapping;

@ConfigMapping(prefix = "ahem.bootstrap")
public interface BootstrapConfig {

    /**
     * API key registered with the admin role at startup when the server has no API key yet. Set it
     * with the {@code AHEM_BOOTSTRAP_API_KEY} environment variable.
     */
    Optional<String> apiKey();
}
