package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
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

import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsRequest;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class CalendarCommandsTest {

    private static final JqMapper MAPPER = JqMapper.create();
    private static final String PUB_X = "11111111-1111-1111-1111-111111111111";
    private static final String PUB_LI = "22222222-2222-2222-2222-222222222222";

    private static WireMockServer wiremock;
    private static String server;

    record Day(String date, List<String> publicationIds) {
    }

    record Finding(String rule, String severity, String date, List<String> publicationIds, String message) {
    }

    record CalendarJson(List<Day> days, List<Finding> findings) {
    }

    record Applied(int scheduled) {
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

    private static String calendarBody() {
        return "{\"days\":[{\"date\":\"2026-12-20\",\"publicationIds\":[\"" + PUB_X + "\",\"" + PUB_LI + "\"]}],"
                + "\"findings\":[{\"rule\":\"MAX_PER_NETWORK_PER_DAY\",\"severity\":\"WARN\","
                + "\"date\":\"2026-12-20\",\"publicationIds\":[\"" + PUB_X + "\"],\"message\":\"Too dense\"}]}";
    }

    private static String publicationsBody() {
        return "{\"items\":["
                + "{\"id\":\"" + PUB_X + "\",\"postId\":null,\"accountId\":null,\"network\":\"x\","
                + "\"format\":\"X_THREAD\",\"status\":\"SCHEDULED\",\"scheduledAt\":\"2026-12-20T12:00:00Z\","
                + "\"approvedAt\":null,\"publishedAt\":null,\"externalId\":null,\"permalink\":null,"
                + "\"failureReason\":null,\"aiGenerated\":false,\"estimatedCostUsd\":null,\"version\":1,"
                + "\"createdAt\":\"2026-12-20T10:00:00Z\",\"updatedAt\":\"2026-12-20T10:00:00Z\","
                + "\"items\":[],\"steps\":[],\"allowedActions\":[]},"
                + "{\"id\":\"" + PUB_LI + "\",\"postId\":null,\"accountId\":null,\"network\":\"linkedin\","
                + "\"format\":\"LINKEDIN_DOCUMENT\",\"status\":\"APPROVED\",\"scheduledAt\":\"2026-12-20T15:00:00Z\","
                + "\"approvedAt\":null,\"publishedAt\":null,\"externalId\":null,\"permalink\":null,"
                + "\"failureReason\":null,\"aiGenerated\":false,\"estimatedCostUsd\":null,\"version\":1,"
                + "\"createdAt\":\"2026-12-20T10:00:00Z\",\"updatedAt\":\"2026-12-20T10:00:00Z\","
                + "\"items\":[],\"steps\":[],\"allowedActions\":[]}"
                + "],\"nextCursor\":null}";
    }

    @Test
    void showReturnsApiResponseInJsonAndGridInTableMode(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch-log/calendar"))
                .withQueryParam("from", equalTo("2026-12-01"))
                .withQueryParam("to", equalTo("2026-12-31"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(calendarBody())));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch-log"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"33333333-3333-3333-3333-333333333333\",\"slug\":\"launch-log\","
                                + "\"title\":\"Launch\",\"timezone\":\"America/Sao_Paulo\"}")));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications"))
                .withQueryParam("series", equalTo("launch-log"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(publicationsBody())));

        LaunchResult json = launcher.launch("calendar", "show", "--server", server, "--api-key", "ahm_test",
                "--from", "2026-12-01", "--to", "2026-12-31", "launch-log");

        assertEquals(0, json.exitCode(), json::getErrorOutput);
        CalendarJson parsed = MAPPER.fromJson(json.getOutput(), CalendarJson.class);
        assertEquals(1, parsed.days().size());
        assertEquals(List.of(PUB_X, PUB_LI), parsed.days().getFirst().publicationIds());
        assertEquals("MAX_PER_NETWORK_PER_DAY", parsed.findings().getFirst().rule());
        wiremock.verify(0, getRequestedFor(urlPathEqualTo("/api/v1/publications")));

        LaunchResult table = launcher.launch("calendar", "show", "--server", server, "--api-key", "ahm_test",
                "--from", "2026-12-01", "--to", "2026-12-31", "--output", "table", "launch-log");

        assertEquals(0, table.exitCode(), table::getErrorOutput);
        String out = table.getOutput();
        assertTrue(out.contains("date"), out);
        assertTrue(out.contains("x"), out);
        assertTrue(out.contains("linkedin"), out);
        assertTrue(out.contains("09:00 SCHEDULED"), out);
        assertTrue(out.contains("12:00 APPROVED"), out);
        assertTrue(out.contains("MAX_PER_NETWORK_PER_DAY(WARN)"), out);
    }

    @Test
    void showFailureExitsWithOne(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/missing/calendar"))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404,"
                                + "\"detail\":\"Missing\",\"instance\":\"/api/v1/series/missing/calendar\"}")));

        LaunchResult result = launcher.launch("calendar", "show", "--server", server, "--api-key", "ahm_test",
                "missing");

        assertEquals(1, result.exitCode());
        assertEquals(404, MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class).status());
    }

    @Test
    void validateAndApplyDefaultSlotsWorkAndReportFailures(QuarkusMainLauncher launcher) {
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/series/launch-log/calendar/validate"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("[{\"rule\":\"SAME_DAY\",\"severity\":\"WARN\",\"date\":\"2026-12-20\","
                                + "\"publicationIds\":[],\"message\":\"Overlap\"}]")));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/series/launch-log/calendar/apply-default-slots"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"scheduled\":3}")));

        LaunchResult validate = launcher.launch("calendar", "validate", "--server", server, "--api-key", "ahm_test",
                "launch-log");
        LaunchResult apply = launcher.launch("calendar", "apply-default-slots", "--server", server,
                "--api-key", "ahm_test", "--start", "2026-12-21", "launch-log");

        assertEquals(0, validate.exitCode(), validate::getErrorOutput);
        Finding[] findings = MAPPER.fromJson(validate.getOutput(), Finding[].class);
        assertEquals(1, findings.length);
        assertEquals("SAME_DAY", findings[0].rule());

        assertEquals(0, apply.exitCode(), apply::getErrorOutput);
        assertEquals(3, MAPPER.fromJson(apply.getOutput(), Applied.class).scheduled());
        var applyRequests = wiremock
                .findAll(postRequestedFor(urlPathEqualTo("/api/v1/series/launch-log/calendar/apply-default-slots")));
        assertEquals(1, applyRequests.size());
        ApplyDefaultSlotsRequest body = MAPPER.fromJson(applyRequests.getFirst().getBodyAsString(),
                ApplyDefaultSlotsRequest.class);
        assertEquals("2026-12-21", body.startDate().toString());

        wiremock.stubFor(post(urlPathEqualTo("/api/v1/series/launch-log/calendar/validate"))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404,"
                                + "\"detail\":\"Missing\",\"instance\":\"/api/v1/series/launch-log/calendar/validate\"}")));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/series/launch-log/calendar/apply-default-slots"))
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"type\":\"about:blank\",\"title\":\"Bad Request\",\"status\":400,"
                                + "\"detail\":\"Bad date\",\"instance\":\"/api/v1/series/launch-log/calendar/apply-default-slots\"}")));

        assertEquals(1, launcher.launch("calendar", "validate", "--server", server, "--api-key", "ahm_test",
                "launch-log").exitCode());
        assertEquals(1, launcher.launch("calendar", "apply-default-slots", "--server", server,
                "--api-key", "ahm_test", "--start", "2026-12-21", "launch-log").exitCode());
    }
}
