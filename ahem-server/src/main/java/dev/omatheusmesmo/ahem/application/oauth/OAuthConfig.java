package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem")
public interface OAuthConfig {

    @WithDefault("http://localhost:8080")
    String publicBaseUrl();

    Map<String, NetworkClientConfig> networks();

    OAuthSettings oauth();

    interface NetworkClientConfig {

        @WithDefault("false")
        boolean enabled();

        Optional<String> clientId();

        Optional<String> clientSecret();
    }

    interface OAuthSettings {

        @WithDefault("PT10M")
        Duration pendingTtl();

        @WithDefault("PT30M")
        Duration refreshWindow();

        @WithDefault("P7D")
        Duration warningWindow();

        @WithDefault("5m")
        String refreshEvery();
    }
}
