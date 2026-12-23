package dev.omatheusmesmo.ahem.application.logging;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.logging")
public interface LoggingConfig {

    /**
     * Request header with the id that the reverse proxy gave the request. Read only when the request comes from a
     * trusted proxy.
     */
    @WithDefault("X-Request-Id")
    String requestIdHeader();
}
