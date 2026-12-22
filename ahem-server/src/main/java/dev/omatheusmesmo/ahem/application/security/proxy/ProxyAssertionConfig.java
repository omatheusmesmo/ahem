package dev.omatheusmesmo.ahem.application.security.proxy;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Verification of the signed assertion that an identity-aware proxy adds to each request.
 */
@ConfigMapping(prefix = "ahem.security.proxy-assertion")
public interface ProxyAssertionConfig {

    @WithDefault("false")
    boolean enabled();

    Optional<String> issuer();

    Optional<List<String>> audiences();

    Optional<URI> jwksUri();

    @WithDefault("/ui/*,/oauth/authorize")
    List<String> paths();

    Optional<String> adminEmail();

    @WithDefault("PT30S")
    Duration clockSkew();

    @WithDefault("PT5S")
    Duration fetchTimeout();

    @WithDefault("PT30S")
    Duration minRefreshInterval();

    @WithDefault("PT1H")
    Duration keysMaxAge();

    @WithDefault("PT24H")
    Duration keysHardMaxAge();
}
