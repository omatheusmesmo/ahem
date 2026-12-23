package dev.omatheusmesmo.ahem.application.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.Network;
import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;

class OAuthConfigTest {

    private static final int ENVIRONMENT_ORDINAL = 300;

    @Test
    void resolvesConfiguredNetworkFromEnvironment() {
        OAuthConfig config = fromEnvironment(Map.of(
                "AHEM_PUBLIC_BASE_URL", "https://ahem.example.com",
                "AHEM_NETWORKS_X_ENABLED", "true",
                "AHEM_NETWORKS_X_CLIENT_ID", "x-client",
                "AHEM_NETWORKS_X_CLIENT_SECRET", "x-secret"));

        NetworkClientSettings.ResolvedClientCredentials resolved = NetworkClientSettings.requireConfigured(config,
                Network.X);
        assertEquals("https://ahem.example.com", config.publicBaseUrl());
        assertEquals("x-client", resolved.clientId());
        assertEquals("x-secret", resolved.clientSecret().reveal());
    }

    @Test
    void errorMessageNamesMissingKeysAndNeverLeaksSecret() {
        String secret = "super-secret-value-do-not-leak";
        OAuthConfig config = fromEnvironment(Map.of(
                "AHEM_NETWORKS_LINKEDIN_ENABLED", "false",
                "AHEM_NETWORKS_LINKEDIN_CLIENT_SECRET", secret));

        NetworkNotConfiguredException failure = assertThrows(NetworkNotConfiguredException.class,
                () -> NetworkClientSettings.requireConfigured(config, Network.LINKEDIN));

        assertTrue(failure.getMessage().contains("ahem.networks.linkedin.enabled=true"));
        assertTrue(failure.getMessage().contains("ahem.networks.linkedin.client-id"));
        assertFalse(failure.getMessage().contains(secret));
    }

    @Test
    void aSharedAppIsOffByDefaultAndRefusedForXAndYouTube() {
        OAuthConfig defaults = fromEnvironment(Map.of("AHEM_NETWORKS_LINKEDIN_ENABLED", "true"));
        assertFalse(NetworkClientSettings.isSharedAppEnabled(defaults, Network.LINKEDIN));
        SharedAppGuard.check(defaults);

        SharedAppGuard.check(fromEnvironment(Map.of("AHEM_NETWORKS_LINKEDIN_SHARED_APP_ENABLED", "true")));
        for (String network : List.of("X", "YOUTUBE")) {
            OAuthConfig shared = fromEnvironment(Map.of("AHEM_NETWORKS_" + network + "_SHARED_APP_ENABLED", "true"));
            IllegalStateException refused = assertThrows(IllegalStateException.class,
                    () -> SharedAppGuard.check(shared));
            assertTrue(refused.getMessage().contains("shared-app.enabled"));
        }
    }

    private static OAuthConfig fromEnvironment(Map<String, String> variables) {
        return new SmallRyeConfigBuilder()
                .withMapping(OAuthConfig.class)
                .withSources(new EnvConfigSource(variables, ENVIRONMENT_ORDINAL))
                .build()
                .getConfigMapping(OAuthConfig.class);
    }
}
