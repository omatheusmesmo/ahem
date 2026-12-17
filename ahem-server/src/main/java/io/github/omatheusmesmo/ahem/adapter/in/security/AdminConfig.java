package io.github.omatheusmesmo.ahem.adapter.in.security;

import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.admin")
public interface AdminConfig {

    /**
     * User name of the only person who signs in to the web UI.
     */
    @WithDefault("admin")
    String username();

    /**
     * Bcrypt hash of the password, in modular crypt format. Nobody can sign in while it is not set.
     */
    Optional<String> passwordHash();
}
