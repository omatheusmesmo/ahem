package dev.omatheusmesmo.ahem.support;

import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

import java.util.Map;

import com.github.tomakehurst.wiremock.WireMockServer;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * Starts a WireMock server to capture outbound notification webhooks in tests and packaged ITs.
 */
public class WebhookTestResource implements QuarkusTestResourceLifecycleManager {

    public static final String SECRET = "test-webhook-signing-secret";
    public static final String PATH = "/hooks/ahem";

    private WireMockServer server;

    @Override
    public Map<String, String> start() {
        server = new WireMockServer(wireMockConfig().dynamicPort());
        server.start();
        String url = "http://127.0.0.1:" + server.port() + PATH;
        return Map.of(
                "ahem.notify.webhook-url", url,
                "ahem.notify.webhook-secret", SECRET,
                "ahem.notify.webhook-timeout", "PT3S");
    }

    @Override
    public void stop() {
        if (server != null) {
            server.stop();
        }
    }

    @Override
    public void inject(TestInjector testInjector) {
        testInjector.injectIntoFields(server,
                new TestInjector.AnnotatedAndMatchesType(InjectWebhookServer.class, WireMockServer.class));
    }
}
