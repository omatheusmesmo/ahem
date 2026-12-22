package dev.omatheusmesmo.ahem.application.security;

import java.time.Duration;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.invitations")
public interface InvitationConfig {

    /**
     * How long an invitation link works after it was created.
     */
    @WithDefault("P7D")
    Duration ttl();
}
