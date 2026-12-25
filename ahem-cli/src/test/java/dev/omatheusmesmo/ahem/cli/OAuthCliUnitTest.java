package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.util.Optional;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import dev.omatheusmesmo.ahem.cli.OAuthClient.ClientRegistrationResponse;
import dev.omatheusmesmo.ahem.cli.OAuthClient.OAuthServerMetadata;
import dev.omatheusmesmo.ahem.cli.OAuthClient.OAuthTokenResponse;
import dev.omatheusmesmo.ahem.cli.Settings.AuthMode;
import dev.omatheusmesmo.ahem.client.ProxyCredentials;
import io.hyperfoil.tools.jjq.mapper.JqMapper;

class OAuthCliUnitTest {

    private static WireMockServer wiremock;
    private static String server;
    private static final JqMapper MAPPER = JqMapper.create();

    @BeforeAll
    static void startServer() {
        wiremock = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wiremock.start();
        server = "http://127.0.0.1:" + wiremock.port();
    }

    @AfterAll
    static void stopServer() {
        wiremock.stop();
    }

    @BeforeEach
    void reset() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @Test
    void computesRfc7636PkceChallengeAndBuildsAuthorizationUrl() {
        String verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        String expected = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
        assertEquals(expected, OAuthClient.computeCodeChallenge(verifier));

        OAuthClient client = new OAuthClient(MAPPER, Clock.systemUTC());
        String url = client.buildAuthorizationUrl(
                "http://localhost:8080/oauth/authorize",
                "ahc_123",
                "http://127.0.0.1:41234/callback",
                "state-1",
                expected,
                "editor");
        assertTrue(url.contains("response_type=code"));
        assertTrue(url.contains("code_challenge_method=S256"));
        assertTrue(url.contains("scope=editor"));
    }

    @Test
    void storedSettingsAndResolverPreserveGlobalFieldsAndPrecedence() {
        StoredSettings base = StoredSettings.empty()
                .withServer(server)
                .withApiKey("ahm_static")
                .withOutput("table")
                .withPretty(Boolean.TRUE)
                .withNoColor(Boolean.TRUE)
                .withDefaultSeries("weekly");

        StoredSettings withOAuth = base.withOAuth("aht_access", "ahr_refresh", "2026-12-20T12:15:00Z", "ahc_1",
                "editor");
        assertEquals("table", withOAuth.output());
        assertEquals(Boolean.TRUE, withOAuth.pretty());
        assertEquals(Boolean.TRUE, withOAuth.noColor());
        assertEquals("weekly", withOAuth.defaultSeries());
        assertEquals("ahm_static", withOAuth.apiKey());

        StoredSettings cleared = withOAuth.clearOAuth();
        assertNull(cleared.accessToken());
        assertNull(cleared.refreshToken());
        assertEquals("table", cleared.output());
        assertEquals("weekly", cleared.defaultSeries());
        assertEquals("ahm_static", cleared.apiKey());

        CliConfig config = stubConfig(server);
        SettingsResolver oauthResolver = new SettingsResolver(config, stubStore(withOAuth),
                new ProfileStore(stubStore(withOAuth), JqMapper.create()));
        Settings resolvedOAuth = oauthResolver.resolveDefault(null, null);
        assertEquals(AuthMode.OAUTH, resolvedOAuth.authMode());
        assertEquals("aht_access", resolvedOAuth.apiKey());

        Settings overridden = oauthResolver.resolveDefault(null, "ahm_flag");
        assertEquals(AuthMode.API_KEY, overridden.authMode());
        assertEquals("ahm_flag", overridden.apiKey());

        SettingsResolver staticResolver = new SettingsResolver(config, stubStore(cleared),
                new ProfileStore(stubStore(cleared), JqMapper.create()));
        Settings resolvedStatic = staticResolver.resolveDefault(null, null);
        assertEquals(AuthMode.API_KEY, resolvedStatic.authMode());
        assertEquals("ahm_static", resolvedStatic.apiKey());
    }

    @Test
    void oauthClientPerformsDiscoveryRegistrationExchangeRefreshAndRevoke() throws Exception {
        wiremock.stubFor(get(urlPathEqualTo("/.well-known/oauth-authorization-server"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""
                        {
                          "issuer": "%s",
                          "authorization_endpoint": "%s/oauth/authorize",
                          "token_endpoint": "%s/oauth/token",
                          "registration_endpoint": "%s/oauth/register",
                          "revocation_endpoint": "%s/oauth/revoke"
                        }
                        """.formatted(server, server, server, server, server))));
        wiremock.stubFor(post(urlPathEqualTo("/oauth/register"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("{\"client_id\":\"ahc_cli\",\"client_name\":\"ahem-cli\"}")));
        wiremock.stubFor(post(urlPathEqualTo("/oauth/token"))
                .withRequestBody(containing("grant_type=authorization_code"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(
                        """
                                {"access_token":"aht_one","refresh_token":"ahr_one","token_type":"Bearer","expires_in":900,"scope":"editor"}
                                """)));
        wiremock.stubFor(post(urlPathEqualTo("/oauth/token"))
                .withRequestBody(containing("grant_type=refresh_token"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(
                        """
                                {"access_token":"aht_two","refresh_token":"ahr_two","token_type":"Bearer","expires_in":900,"scope":"editor"}
                                """)));
        wiremock.stubFor(post(urlPathEqualTo("/oauth/revoke"))
                .willReturn(aResponse().withStatus(200)));

        OAuthClient client = new OAuthClient(MAPPER, Clock.systemUTC());
        ServerConnection connection = new ServerConnection(server, ProxyCredentials.none(), false);
        OAuthServerMetadata meta = client.discover(connection);
        ClientRegistrationResponse reg = client.register(connection, meta.registrationEndpoint(), "ahem-cli",
                "http://127.0.0.1:8765/callback");
        assertEquals("ahc_cli", reg.clientId());

        OAuthTokenResponse exchanged = client.exchangeCode(connection, meta.tokenEndpoint(), reg.clientId(), "ahcode_abc",
                "http://127.0.0.1:8765/callback", "verifier");
        assertEquals("aht_one", exchanged.accessToken());
        assertEquals("ahr_one", exchanged.refreshToken());

        OAuthTokenResponse refreshed = client.refresh(connection, meta.tokenEndpoint(), reg.clientId(),
                exchanged.refreshToken());
        assertEquals("aht_two", refreshed.accessToken());
        assertEquals("ahr_two", refreshed.refreshToken());

        assertTrue(client.revoke(connection, meta.revocationEndpoint(), reg.clientId(), refreshed.refreshToken()));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/oauth/revoke"))
                .withRequestBody(containing("token=ahr_two")));
    }

    private static CliConfig stubConfig(String serverUrl) {
        return new CliConfig() {
            @Override
            public String version() {
                return "1.0.0";
            }

            @Override
            public String commit() {
                return "abc";
            }

            @Override
            public String sourceUrl() {
                return "https://example.com";
            }

            @Override
            public String server() {
                return serverUrl;
            }

            @Override
            public Optional<Path> configFile() {
                return Optional.empty();
            }

            @Override
            public Optional<Path> historyFile() {
                return Optional.empty();
            }
        };
    }

    private static SettingsStore stubStore(StoredSettings stored) {
        return new SettingsStore(stubConfig(server), MAPPER) {
            @Override
            public Optional<StoredSettings> read() {
                return Optional.of(stored);
            }
        };
    }
}
