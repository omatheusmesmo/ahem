package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import dev.omatheusmesmo.ahem.cli.OAuthClient.DeviceCodeResponse;
import dev.omatheusmesmo.ahem.cli.OAuthClient.OAuthTokenResponse;
import dev.omatheusmesmo.ahem.client.ProxyCredentials;
import io.hyperfoil.tools.jjq.mapper.JqMapper;

@Timeout(30)
class DeviceLoginTest {

    private static final DeviceCodeResponse DEVICE = new DeviceCodeResponse("ahdc_secret", "BCDF-GHJK",
            "https://ahem.example/ui/device", 600, 10L);

    private static WireMockServer wiremock;
    private static String server;

    private final List<Long> waits = new ArrayList<>();
    private Instant now = Instant.parse("2026-12-25T12:00:00Z");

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
        wiremock.resetAll();
    }

    @Test
    void waitsTheIntervalAndSlowsDownWhenTold() throws Exception {
        answerInTurn(oauthError("authorization_pending"), oauthError("slow_down"),
                oauthError("authorization_pending"), tokens());

        OAuthTokenResponse issued = await();

        assertEquals("aht_device", issued.accessToken());
        assertEquals(List.of(10L, 10L, 15L, 15L), waits);
        wiremock.verify(4, postRequestedFor(urlPathEqualTo("/oauth/token"))
                .withRequestBody(containing("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Adevice_code"))
                .withRequestBody(containing("device_code=ahdc_secret")));
    }

    @Test
    void waitsAsLongAsARateLimitAsks() throws Exception {
        answerInTurn(aResponse().withStatus(429).withHeader("Retry-After", "42"), tokens());

        await();

        assertEquals(List.of(10L, 42L), waits);
    }

    @Test
    void aDenialEndsTheWaitWithTheAuthenticationExitCode() {
        answerInTurn(oauthError("access_denied"));

        CliException denied = assertThrows(CliException.class, this::await);

        assertEquals(CliException.AUTHENTICATION, denied.exitCode());
        assertEquals("Sign-in denied", denied.title());
    }

    @Test
    void anExpiredAnswerEndsTheWait() {
        answerInTurn(oauthError("expired_token"));

        assertEquals("Sign-in expired", assertThrows(CliException.class, this::await).title());
    }

    @Test
    void stopsPollingOnceTheCodeHasExpired() {
        answerInTurn(oauthError("authorization_pending"));

        CliException expired = assertThrows(CliException.class, this::await);

        assertEquals("Sign-in expired", expired.title());
        wiremock.verify(59, postRequestedFor(urlPathEqualTo("/oauth/token")));
    }

    private OAuthTokenResponse await() throws CliException {
        OAuthClient oauth = new OAuthClient(JqMapper.create(), Clock.systemUTC());
        DeviceLogin login = new DeviceLogin(oauth, clock(), duration -> {
            waits.add(duration.toSeconds());
            now = now.plus(duration);
        });
        return login.await(new ServerConnection(server, ProxyCredentials.none(), false), server + "/oauth/token", "ahc_device",
                DEVICE);
    }

    private Clock clock() {
        return new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now;
            }
        };
    }

    private static void answerInTurn(ResponseDefinitionBuilder... answers) {
        for (int index = 0; index < answers.length; index++) {
            String state = state(index);
            wiremock.stubFor(post(urlPathEqualTo("/oauth/token"))
                    .inScenario("poll")
                    .whenScenarioStateIs(state)
                    .willSetStateTo(index == answers.length - 1 ? state : state(index + 1))
                    .willReturn(answers[index]));
        }
    }

    private static String state(int index) {
        return index == 0 ? Scenario.STARTED : "poll-" + index;
    }

    private static ResponseDefinitionBuilder oauthError(String error) {
        return aResponse().withStatus(400).withHeader("Content-Type", "application/json")
                .withBody("{\"error\":\"" + error + "\"}");
    }

    private static ResponseDefinitionBuilder tokens() {
        return aResponse().withHeader("Content-Type", "application/json").withBody(
                """
                        {"access_token":"aht_device","refresh_token":"ahr_device","token_type":"Bearer","expires_in":900,"scope":"reader"}
                        """);
    }
}
