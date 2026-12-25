package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class RateLimitCommandsTest {

    private static final Path CONFIG = Path.of("target/cli-test/config.json");
    private static final JqMapper MAPPER = JqMapper.create();
    private static final String INFO_PATH = "/api/v1/info";

    private static WireMockServer wiremock;
    private static String server;

    record ErrorOutput(int status, String title, String detail, Long retryAfterSeconds) {
    }

    @BeforeAll
    static void startServer() {
        wiremock = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wiremock.start();
        server = "http://localhost:" + wiremock.port();
    }

    @AfterAll
    static void stopServer() {
        wiremock.stop();
    }

    @BeforeEach
    void reset() throws IOException {
        wiremock.resetAll();
        Files.deleteIfExists(CONFIG);
        Files.createDirectories(CONFIG.getParent());
    }

    @AfterEach
    void forget() throws IOException {
        Files.deleteIfExists(CONFIG);
    }

    @Test
    void aRefusalOfAProxySaysHowLongToWait(QuarkusMainLauncher launcher) {
        answerInfo(proxyPage().withHeader("Retry-After", "10"));

        ErrorOutput error = failureOfInfo(launcher);

        assertEquals(429, error.status());
        assertEquals("Rate limited in front of Ahem", error.title());
        assertTrue(error.detail().contains("Wait 10 seconds before trying again"), error::detail);
        assertEquals(10L, error.retryAfterSeconds());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo(INFO_PATH)));
    }

    @Test
    void aRefusalWithoutAWaitHasNoWaitField(QuarkusMainLauncher launcher) {
        answerInfo(proxyPage());

        LaunchResult result = info(launcher);

        assertEquals(1, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("did not say how long to wait"), result::getErrorOutput);
        assertFalse(result.getErrorOutput().contains("retryAfterSeconds"), result::getErrorOutput);
    }

    @Test
    void aDateInThePastMeansNoWaitAndAnUnreadableValueIsIgnored(QuarkusMainLauncher launcher) {
        answerInfo(proxyPage().withHeader("Retry-After", "Wed, 21 Oct 2015 07:28:00 GMT"));
        assertEquals(0L, failureOfInfo(launcher).retryAfterSeconds());

        answerInfo(proxyPage().withHeader("Retry-After", "soon"));
        assertEquals(null, failureOfInfo(launcher).retryAfterSeconds());
    }

    @Test
    void aRefusalOfAhemKeepsItsOwnTitleAndDetail(QuarkusMainLauncher launcher) {
        answerInfo(aResponse().withStatus(429).withHeader("Content-Type", "application/problem+json")
                .withHeader("Retry-After", "7")
                .withBody("{\"title\":\"Too Many Requests\",\"status\":429,"
                        + "\"detail\":\"Too many requests to the api surface. Retry after 7 seconds.\"}"));

        ErrorOutput error = failureOfInfo(launcher);

        assertEquals("Too Many Requests", error.title());
        assertEquals("Too many requests to the api surface. Retry after 7 seconds.", error.detail());
        assertEquals(7L, error.retryAfterSeconds());
    }

    @Test
    void aRefusedTokenRefreshIsNotReportedAsAnExpiredSession(QuarkusMainLauncher launcher) throws IOException {
        Files.write(CONFIG, MAPPER.toJsonBytes(StoredSettings.empty()
                .withOAuth("aht_old", "ahr_old", "2020-01-01T00:00:00Z", "ahc_1", "editor")));
        wiremock.stubFor(get(urlPathEqualTo("/.well-known/oauth-authorization-server"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"token_endpoint\":\"" + server + "/oauth/token\"}")));
        wiremock.stubFor(post(urlPathEqualTo("/oauth/token"))
                .willReturn(proxyPage().withHeader("Retry-After", "10")));

        LaunchResult result = launcher.launch("info", "--server", server);

        assertEquals(1, result.exitCode(), result::getErrorOutput);
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertEquals("Rate limited in front of Ahem", error.title());
        assertEquals(10L, error.retryAfterSeconds());
    }

    private static ResponseDefinitionBuilder proxyPage() {
        return aResponse().withStatus(429).withHeader("Content-Type", "text/html")
                .withBody("<html><body>You are being rate limited</body></html>");
    }

    private static void answerInfo(ResponseDefinitionBuilder response) {
        wiremock.stubFor(get(urlPathEqualTo(INFO_PATH)).willReturn(response));
    }

    private static LaunchResult info(QuarkusMainLauncher launcher) {
        return launcher.launch("info", "--server", server, "--api-key", "ahm_test");
    }

    private static ErrorOutput failureOfInfo(QuarkusMainLauncher launcher) {
        LaunchResult result = info(launcher);
        assertEquals(1, result.exitCode(), result::getErrorOutput);
        return MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
    }
}
