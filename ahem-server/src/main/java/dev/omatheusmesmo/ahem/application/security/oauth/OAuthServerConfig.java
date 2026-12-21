package dev.omatheusmesmo.ahem.application.security.oauth;

import java.time.Duration;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.oauth-server")
public interface OAuthServerConfig {

    @WithDefault("PT2M")
    Duration codeTtl();

    @WithDefault("PT15M")
    Duration accessTokenTtl();

    @WithDefault("P30D")
    Duration refreshTokenTtl();

    @WithDefault("30")
    int registrationRateLimitPerMinute();

    @WithDefault("true")
    boolean registrationEnabled();
}
