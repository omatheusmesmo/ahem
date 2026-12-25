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

    @WithDefault("true")
    boolean registrationEnabled();

    /** How long a device sign-in waits for a person to enter its code. */
    @WithDefault("PT10M")
    Duration deviceCodeTtl();

    /** The wait between two polls of the token endpoint that a device is told to keep. */
    @WithDefault("PT10S")
    Duration devicePollInterval();

    /** Most device sign-ins waiting at once on the instance. */
    @WithDefault("500")
    int maxDeviceAuthorizations();

    /** Most device sign-ins waiting at once for one client. */
    @WithDefault("5")
    int maxDeviceAuthorizationsPerClient();
}
