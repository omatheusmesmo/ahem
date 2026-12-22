package dev.omatheusmesmo.ahem.support;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

import java.util.Map;

import com.github.tomakehurst.wiremock.WireMockServer;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * Turns proxy assertion verification on and serves the signing keys. The keys endpoint starts broken, so that a test
 * can see the server while it has never fetched a key.
 */
public class ProxyIssuerResource implements QuarkusTestResourceLifecycleManager {

    public static final String CERTS_PATH = "/cdn-cgi/access/certs";
    public static final String OWNER_EMAIL = "owner@example.com";

    private WireMockServer server;

    @Override
    public Map<String, String> start() {
        server = new WireMockServer(wireMockConfig().dynamicPort());
        server.start();
        server.stubFor(get(urlPathEqualTo(CERTS_PATH)).willReturn(aResponse().withStatus(503)));
        return Map.of(
                "ahem.security.proxy-assertion.enabled", "true",
                "ahem.security.proxy-assertion.issuer", ProxyTokens.ISSUER,
                "ahem.security.proxy-assertion.audiences", ProxyTokens.AUDIENCE + "," + ProxyTokens.API_AUDIENCE,
                "ahem.security.proxy-assertion.jwks-uri", "http://localhost:" + server.port() + CERTS_PATH,
                "ahem.security.proxy-assertion.paths", "/ui/*,/oauth/authorize,/api/*,/mcp/*",
                "ahem.security.proxy-assertion.admin-email", OWNER_EMAIL,
                "ahem.security.proxy-assertion.fetch-timeout", "PT2S",
                "ahem.security.proxy-assertion.min-refresh-interval", "PT3S");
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
                new TestInjector.AnnotatedAndMatchesType(InjectProxyIssuer.class, WireMockServer.class));
    }
}
