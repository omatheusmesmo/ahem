package dev.omatheusmesmo.ahem.application.security;

import java.util.Optional;

import io.smallrye.config.ConfigMapping;

@ConfigMapping(prefix = "ahem.security.passkeys")
public interface PasskeyConfig {

    /**
     * Where the browser opens the web UI: {@code https://<domain name>} or {@code http://localhost}, each with an
     * optional port. Unset means that passkeys are not available.
     */
    Optional<String> origin();
}
