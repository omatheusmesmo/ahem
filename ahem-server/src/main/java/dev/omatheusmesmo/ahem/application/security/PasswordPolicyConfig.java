package dev.omatheusmesmo.ahem.application.security;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.security.password")
public interface PasswordPolicyConfig {

    /**
     * Minimum number of characters of a new password. The server refuses to start with a value below 20 and
     * accepts up to 128.
     */
    @WithDefault("20")
    int minLength();
}
