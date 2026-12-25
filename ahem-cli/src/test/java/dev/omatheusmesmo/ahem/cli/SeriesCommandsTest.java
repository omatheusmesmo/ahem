package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class SeriesCommandsTest {

    private static final JqMapper MAPPER = JqMapper.create();
    private static final String FIRST_ID = "3f2504e0-4f89-11d3-9a0c-0305e82c3301";
    private static final String SECOND_ID = "6ba7b810-9dad-11d1-80b4-00c04fd430c8";

    private static WireMockServer wiremock;
    private static String server;

    record Series(String id, String slug, String title, String timezone, List<String> quietWeekdays) {
    }

    record ErrorOutput(boolean error, int status, String title, String detail) {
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
    void clean() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    private static String seriesBody(String id, String slug, String title) {
        return "{\"id\":\"" + id + "\",\"slug\":\"" + slug + "\",\"title\":\"" + title + "\","
                + "\"timezone\":\"Europe/Lisbon\"}";
    }

    private static String seriesListBody() {
        return "[" + seriesBody(FIRST_ID, "launch-log", "Launch Log") + ","
                + seriesBody(SECOND_ID, "field-notes", "Field Notes") + "]";
    }

    @Test
    void listSendsDefaultPagingAndPrintsTheSeries(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series"))
                .withQueryParam("page", equalTo("0"))
                .withQueryParam("size", equalTo("20"))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(seriesListBody())));

        LaunchResult result = launcher.launch("series", "list", "--server", server, "--api-key", "ahm_test");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        Series[] rows = MAPPER.fromJson(result.getOutput(), Series[].class);
        assertEquals(2, rows.length);
        assertEquals("launch-log", rows[0].slug());
        assertEquals("Launch Log", rows[0].title());
        assertEquals("Europe/Lisbon", rows[0].timezone());
        assertEquals("field-notes", rows[1].slug());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/series"))
                .withQueryParam("page", equalTo("0"))
                .withQueryParam("size", equalTo("20"))
                .withHeader("Authorization", equalTo("Bearer ahm_test")));
    }

    @Test
    void listSendsTheRequestedPaging(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series"))
                .withQueryParam("page", equalTo("1"))
                .withQueryParam("size", equalTo("5"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(seriesListBody())));

        LaunchResult result = launcher.launch("series", "list", "--server", server, "--api-key", "ahm_test",
                "--page", "1", "--size", "5");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        Series[] rows = MAPPER.fromJson(result.getOutput(), Series[].class);
        assertEquals(2, rows.length);
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/series"))
                .withQueryParam("page", equalTo("1"))
                .withQueryParam("size", equalTo("5")));
    }

    @Test
    void listReportsAServerProblem(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series")).willReturn(aResponse().withStatus(500)
                .withHeader("Content-Type", "application/problem+json").withBody(
                        "{\"type\":\"about:blank\",\"title\":\"Internal Server Error\",\"status\":500,"
                                + "\"detail\":\"Database unavailable\",\"instance\":\"/api/v1/series\"}")));

        LaunchResult result = launcher.launch("series", "list", "--server", server, "--api-key", "ahm_test");

        assertEquals(1, result.exitCode());
        assertEquals("", result.getOutput());
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertTrue(error.error());
        assertEquals(500, error.status());
        assertEquals("Internal Server Error", error.title());
    }

    @Test
    void getPrintsTheSeries(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch-log"))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(seriesBody(FIRST_ID, "launch-log", "Launch Log"))));

        LaunchResult result = launcher.launch("series", "get", "--server", server, "--api-key", "ahm_test",
                "launch-log");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        Series series = MAPPER.fromJson(result.getOutput(), Series.class);
        assertEquals(FIRST_ID, series.id());
        assertEquals("launch-log", series.slug());
        assertEquals("Launch Log", series.title());
        assertEquals("Europe/Lisbon", series.timezone());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/series/launch-log"))
                .withHeader("Authorization", equalTo("Bearer ahm_test")));
    }

    @Test
    void createSendsTheQuietWeekdaysInCapitals(QuarkusMainLauncher launcher) {
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/series")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(quietSeriesBody("[\"SUNDAY\"]"))));

        LaunchResult result = launcher.launch("series", "create", "launch-log", "--title", "Launch Log",
                "--quiet-weekday", "sunday", "--quiet-weekday", "SATURDAY", "--server", server, "--api-key", "ahm_test");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertEquals(List.of("SUNDAY"), MAPPER.fromJson(result.getOutput(), Series.class).quietWeekdays());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/series"))
                .withRequestBody(matchingJsonPath("$.quietWeekdays[0]", equalTo("SUNDAY")))
                .withRequestBody(matchingJsonPath("$.quietWeekdays[1]", equalTo("SATURDAY")))
                .withRequestBody(matchingJsonPath("$.title", equalTo("Launch Log"))));
    }

    @Test
    void updateRemovesTheQuietWeekdaysOnlyWhenAskedTo(QuarkusMainLauncher launcher) {
        wiremock.stubFor(patch(urlPathEqualTo("/api/v1/series/launch-log")).willReturn(aResponse()
                .withHeader("Content-Type", "application/json").withBody(quietSeriesBody("[]"))));

        LaunchResult neither = launcher.launch("series", "update", "launch-log", "--server", server, "--api-key",
                "ahm_test");
        LaunchResult removed = launcher.launch("series", "update", "launch-log", "--no-quiet-weekdays",
                "--server", server, "--api-key", "ahm_test");

        assertEquals(2, neither.exitCode(), neither::getErrorOutput);
        assertEquals(0, removed.exitCode(), removed::getErrorOutput);
        wiremock.verify(1, patchRequestedFor(urlPathEqualTo("/api/v1/series/launch-log"))
                .withRequestBody(equalToJson("{\"quietWeekdays\":[]}")));
    }

    private static String quietSeriesBody(String days) {
        return seriesBody(FIRST_ID, "launch-log", "Launch Log").replace("}", ",\"quietWeekdays\":" + days + "}");
    }

    @Test
    void getReportsAServerProblem(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/missing")).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/problem+json").withBody(
                        "{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404,"
                                + "\"detail\":\"There is no series missing\",\"instance\":\"/api/v1/series/missing\"}")));

        LaunchResult result = launcher.launch("series", "get", "--server", server, "--api-key", "ahm_test", "missing");

        assertEquals(1, result.exitCode());
        assertEquals("", result.getOutput());
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertTrue(error.error());
        assertEquals(404, error.status());
        assertEquals("Not Found", error.title());
    }

    private static String shiftPlan(boolean applied, boolean blocked) {
        return """
                {"applied":%s,"blocked":%s,"timezone":"UTC","confirmationHash":"abc",
                 "publications":[{"id":"%s","accountId":"%s","network":"youtube","status":"APPROVED",
                   "statusAfter":"APPROVED","scheduledAt":"2027-01-08T12:00:00Z",
                   "newScheduledAt":"2027-01-05T12:00:00Z","madeForKids":false}],
                 "skipped":[{"id":"%s","network":"x","status":"PUBLISHED","scheduledAt":"2027-01-09T12:00:00Z"}],
                 "needsApproval":[],"findings":[]}
                """.formatted(applied, blocked, FIRST_ID, SECOND_ID, SECOND_ID);
    }

    @Test
    void shiftPreviewsThenAppliesTheConfirmedPlan(QuarkusMainLauncher launcher) {
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/series/launch-log/shift"))
                .withRequestBody(matchingJsonPath("$[?(@.apply == false)]"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(shiftPlan(false, false))));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/series/launch-log/shift"))
                .withRequestBody(matchingJsonPath("$[?(@.apply == true)]"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(shiftPlan(true, false))));

        LaunchResult result = launcher.launch("series", "shift", "launch-log", "--from", "2027-01-08", "--by=-3",
                "--keep-approved", "--yes", "--made-for-kids", "false", "--server", server, "--api-key", "ahm_test");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().contains("\"applied\":true"), result::getOutput);
        assertTrue(result.getErrorOutput().contains("Not moved"), result::getErrorOutput);
        wiremock.verify(postRequestedFor(urlPathEqualTo("/api/v1/series/launch-log/shift"))
                .withRequestBody(matchingJsonPath("$.byDays", equalTo("-3")))
                .withRequestBody(matchingJsonPath("$.confirmationHash", equalTo("abc"))));
    }

    @Test
    void aBlockedShiftAppliesNothing(QuarkusMainLauncher launcher) {
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/series/launch-log/shift"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(shiftPlan(false, true))));

        LaunchResult result = launcher.launch("series", "shift", "launch-log", "--from", "2027-01-08", "--by", "1",
                "--yes", "--server", server, "--api-key", "ahm_test");

        assertEquals(CliException.BLOCKED, result.exitCode(), result::getErrorOutput);
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/series/launch-log/shift")));
    }

    @Test
    void shiftWithoutATerminalOrYesIsRefused(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("series", "shift", "launch-log", "--from", "2027-01-08", "--by", "1",
                "--server", server, "--api-key", "ahm_test");

        assertEquals(CliException.USAGE_ERROR, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("without a TTY"), result::getErrorOutput);
    }
}
