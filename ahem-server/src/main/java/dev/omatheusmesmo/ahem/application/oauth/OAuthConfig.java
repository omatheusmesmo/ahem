package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem")
public interface OAuthConfig {

    String DEFAULT_PUBLIC_BASE_URL = "http://localhost:8080";

    @WithDefault(DEFAULT_PUBLIC_BASE_URL)
    String publicBaseUrl();

    Map<String, NetworkClientConfig> networks();

    OAuthSettings oauth();

    interface NetworkClientConfig {

        @WithDefault("false")
        boolean enabled();

        Optional<String> clientId();

        Optional<String> clientSecret();

        /** A login configuration of the app. Only Instagram reads it: with one, it connects with Unified Login. */
        Optional<String> configurationId();

        SharedApp sharedApp();
    }

    interface SharedApp {

        /** Whether users other than the instance administrator may connect through the app of the instance. */
        @WithDefault("false")
        boolean enabled();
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
