package dev.omatheusmesmo.ahem.support;

import java.util.Map;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * Configures fake OAuth client credentials and disables the background scheduler so OAuth tests
 * drive token refreshes deterministically.
 */
public class OAuthTestResource implements QuarkusTestResourceLifecycleManager {

    public static final String X_CLIENT_ID = "fake-x-client-id";
    public static final String X_CLIENT_SECRET = "fake-x-client-secret";

    @Override
    public Map<String, String> start() {
        return Map.of(
                "ahem.public-base-url", "http://localhost:8080",
                "ahem.networks.x.enabled", "true",
                "ahem.networks.x.client-id", X_CLIENT_ID,
                "ahem.networks.x.client-secret", X_CLIENT_SECRET,
                "ahem.networks.instagram.enabled", "true",
                "ahem.networks.instagram.client-id", "fake-ig-client-id",
                "ahem.networks.instagram.client-secret", "fake-ig-client-secret",
                "quarkus.scheduler.enabled", "false");
    }

    @Override
    public void stop() {
    }
}
