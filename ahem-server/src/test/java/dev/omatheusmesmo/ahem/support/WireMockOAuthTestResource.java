package dev.omatheusmesmo.ahem.support;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

import java.util.Map;

import com.github.tomakehurst.wiremock.WireMockServer;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * Starts a WireMock server for fake OAuth provider HTTP calls and disables the background scheduler
 * so tests drive token refreshes deterministically.
 */
public class WireMockOAuthTestResource implements QuarkusTestResourceLifecycleManager {

    private static volatile WireMockServer server;

    @Override
    public Map<String, String> start() {
        server = new WireMockServer(options().dynamicPort());
        server.start();
        return Map.of(
                "quarkus.rest-client.fake-oauth.url", server.baseUrl(),
                "ahem.public-base-url", "http://localhost:8080",
                "ahem.networks.x.enabled", "true",
                "ahem.networks.x.client-id", "fake-x-client-id",
                "ahem.networks.x.client-secret", "fake-x-client-secret",
                "ahem.networks.instagram.enabled", "true",
                "ahem.networks.instagram.client-id", "fake-ig-client-id",
                "ahem.networks.instagram.client-secret", "fake-ig-client-secret",
                "quarkus.scheduler.enabled", "false");
    }

    @Override
    public void stop() {
        if (server != null) {
            server.stop();
            server = null;
        }
    }

    public static WireMockServer server() {
        if (server == null) {
            throw new IllegalStateException("WireMock server is not running");
        }
        return server;
    }
}
