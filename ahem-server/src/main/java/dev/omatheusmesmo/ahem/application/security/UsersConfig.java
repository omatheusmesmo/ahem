package dev.omatheusmesmo.ahem.application.security;

import java.time.Duration;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.users")
public interface UsersConfig {

    /** How often an unfinished deletion is tried again. */
    @WithDefault("1m")
    Duration deletionRetryEvery();

    /**
     * How long a deletion waits for an unavailable key provider before it removes the tokens it cannot read without
     * revoking them.
     */
    @WithDefault("24h")
    Duration deletionRevocationDeadline();
}
