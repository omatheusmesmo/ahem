package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class MetricsCommandsTest {

    private static final JqMapper MAPPER = JqMapper.create();
    private static final String PUB_ID = "3f2504e0-4f89-11d3-9a0c-0305e82c3301";
    private static final String SNAP_ID = "6ba7b810-9dad-11d1-80b4-00c04fd430c8";

    private static WireMockServer wiremock;
    private static String server;

    @TempDir
    Path tempDir;

    record Snapshot(String id, String publicationId, Long impressions, Long saves, String source, String note) {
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

    @Test
    void showPrintsSeriesMetrics(QuarkusMainLauncher launcher) {
        String body = "{\"series\":\"launch-log\",\"timezone\":\"America/Sao_Paulo\",\"checkpointHours\":48,"
                + "\"derivedMetricsDisclosure\":\"Per-1,000 metrics are Ahem-computed values.\","
                + "\"rows\":[{\"publicationId\":\"" + PUB_ID + "\",\"postOrdinal\":1,\"post\":\"01\","
                + "\"network\":\"instagram\",\"format\":\"carousel\",\"postedAtLocal\":\"2026-12-10 12:00\","
                + "\"linkedinFormat\":\"carousel\",\"hoursAfterPublish\":48,\"impressions\":2000,\"saves\":50,"
                + "\"savesPer1000\":25.00,\"notes\":\"strong hook\"}]}";
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch-log/metrics"))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(body)));

        LaunchResult result = launcher.launch("metrics", "show", "--server", server, "--api-key", "ahm_test",
                "launch-log");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().contains("\"series\":\"launch-log\""));
        assertTrue(result.getOutput().contains("Ahem-computed"));
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/series/launch-log/metrics")));
    }

    @Test
    void csvPrintsToStdoutAndWritesToFile(QuarkusMainLauncher launcher) throws Exception {
        String csv = "post,network,format,posted_at_brt,linkedin_format,impressions,likes,comments,reposts,saves,"
                + "profile_visits,follows,link_clicks,video_views,avg_watch_seconds,saves_per_1000,notes\n"
                + "01,instagram,carousel,2026-12-10 12:00,carousel,2000,100,10,5,50,,,,,,25.00,"
                + "\"note, \"\"quoted\"\"\"\n";
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch-log/metrics.csv"))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .willReturn(aResponse().withHeader("Content-Type", "text/csv;charset=UTF-8").withBody(csv)));

        LaunchResult stdoutResult = launcher.launch("metrics", "csv", "--server", server, "--api-key", "ahm_test",
                "launch-log");
        assertEquals(0, stdoutResult.exitCode(), stdoutResult::getErrorOutput);
        assertEquals(csv.stripTrailing(), stdoutResult.getOutput().stripTrailing());

        Path outFile = tempDir.resolve("nested/metrics.csv");
        LaunchResult fileResult = launcher.launch("metrics", "csv", "--server", server, "--api-key", "ahm_test",
                "--out", outFile.toString(), "launch-log");
        assertEquals(0, fileResult.exitCode(), fileResult::getErrorOutput);
        assertEquals(csv, Files.readString(outFile, StandardCharsets.UTF_8));
        wiremock.verify(2, getRequestedFor(urlPathEqualTo("/api/v1/series/launch-log/metrics.csv")));
    }

    @Test
    void collectTriggersManualCollection(QuarkusMainLauncher launcher) {
        String body = "{\"id\":\"" + SNAP_ID + "\",\"publicationId\":\"" + PUB_ID + "\","
                + "\"capturedAt\":\"2026-12-12T12:00:00Z\",\"hoursAfterPublish\":48,"
                + "\"impressions\":1500,\"saves\":30,\"source\":\"API\",\"note\":null}";
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/metrics/collect"))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .willReturn(aResponse().withStatus(201)
                        .withHeader("Content-Type", "application/json").withBody(body)));

        LaunchResult result = launcher.launch("metrics", "collect", "--server", server, "--api-key", "ahm_test",
                PUB_ID);

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        Snapshot snapshot = MAPPER.fromJson(result.getOutput(), Snapshot.class);
        assertEquals("API", snapshot.source());
        assertEquals(1500L, snapshot.impressions());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/metrics/collect")));
    }

    @Test
    void setSendsManualMetricsAndRequiresAtLeastOneValue(QuarkusMainLauncher launcher) {
        String body = "{\"id\":\"" + SNAP_ID + "\",\"publicationId\":\"" + PUB_ID + "\","
                + "\"capturedAt\":\"2026-12-12T12:00:00Z\",\"hoursAfterPublish\":48,"
                + "\"impressions\":2000,\"saves\":50,\"source\":\"MANUAL\",\"note\":\"manual entry\"}";
        wiremock.stubFor(put(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/metrics/manual"))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json").withBody(body)));

        LaunchResult result = launcher.launch("metrics", "set", "--server", server, "--api-key", "ahm_test",
                PUB_ID, "--impressions", "2000", "--saves", "50", "--note", "manual entry");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        Snapshot snapshot = MAPPER.fromJson(result.getOutput(), Snapshot.class);
        assertEquals("MANUAL", snapshot.source());
        assertEquals(2000L, snapshot.impressions());
        assertEquals(50L, snapshot.saves());
        assertEquals("manual entry", snapshot.note());
        wiremock.verify(1, putRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/metrics/manual")));

        LaunchResult invalid = launcher.launch("metrics", "set", "--server", server, "--api-key", "ahm_test",
                PUB_ID);
        assertEquals(2, invalid.exitCode());
    }
}
