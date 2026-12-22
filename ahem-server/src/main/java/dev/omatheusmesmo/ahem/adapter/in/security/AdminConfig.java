package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.admin")
public interface AdminConfig {

    /**
     * User name of the bootstrap administrator.
     */
    @WithDefault("admin")
    String username();

    /**
     * Argon2id PHC hash of the password ($argon2id$v=19$...). Nobody can sign in while it is not set.
     */
    Optional<String> passwordHash();

    /**
     * E-mail address of the bootstrap administrator, stored at start while it has none.
     */
    Optional<String> email();
}
