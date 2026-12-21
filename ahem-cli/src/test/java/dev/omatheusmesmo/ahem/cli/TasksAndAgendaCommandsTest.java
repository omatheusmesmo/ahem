package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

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
class TasksAndAgendaCommandsTest {

    private static final JqMapper MAPPER = JqMapper.create();
    private static final String TASK_ID = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String PUB_ID = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";

    private static WireMockServer wiremock;
    private static String server;

    record TaskJson(String id, String publicationId, String kind, String title, String status) {
    }

    record AgendaPubJson(String id, String localTime, String network, String format, String status, String permalink,
            List<TaskJson> tasks) {
    }

    record AgendaDayJson(String date, List<AgendaPubJson> publications) {
    }

    record AgendaJson(String seriesSlug, String seriesTitle, String timezone, String language,
            List<AgendaDayJson> days) {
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

    private static String taskJson(String status) {
        return "{\"id\":\"" + TASK_ID + "\",\"publicationId\":\"" + PUB_ID + "\",\"kind\":\"NEEDS_ATTENTION\","
                + "\"title\":\"Publication needs attention\",\"instructions\":\"Insufficient credits\",\"link\":null,"
                + "\"status\":\"" + status + "\",\"createdAt\":\"2026-12-20T10:00:00Z\",\"completedAt\":null}";
    }

    private static String agendaBody() {
        return "{\"seriesSlug\":\"launch-log\",\"seriesTitle\":\"Launch Log\",\"timezone\":\"America/Sao_Paulo\","
                + "\"language\":\"pt\",\"days\":[{\"date\":\"2026-12-20\",\"publications\":[{"
                + "\"id\":\"" + PUB_ID + "\",\"postId\":null,\"postTitle\":\"Intro\",\"localTime\":\"10:00\","
                + "\"scheduledAt\":\"2026-12-20T13:00:00Z\",\"network\":\"x\",\"format\":\"X_THREAD\","
                + "\"status\":\"PUBLISHED\",\"permalink\":\"https://x.test/ahem/1\",\"tasks\":["
                + taskJson("OPEN") + "]}]}]}";
    }

    @Test
    void tasksListDoneAndDismissWork(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/tasks"))
                .withQueryParam("status", equalTo("OPEN"))
                .withQueryParam("series", equalTo("launch-log"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("[" + taskJson("OPEN") + "]")));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/tasks/" + TASK_ID + "/complete"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(taskJson("DONE"))));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/tasks/" + TASK_ID + "/dismiss"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(taskJson("DISMISSED"))));

        LaunchResult list = launcher.launch("tasks", "list", "--server", server, "--api-key", "ahm_test",
                "--status", "OPEN", "--series", "launch-log");
        assertEquals(0, list.exitCode(), list::getErrorOutput);
        TaskJson[] listed = MAPPER.fromJson(list.getOutput(), TaskJson[].class);
        assertEquals(1, listed.length);
        assertEquals(TASK_ID, listed[0].id());
        assertEquals("OPEN", listed[0].status());

        LaunchResult table = launcher.launch("tasks", "list", "--server", server, "--api-key", "ahm_test",
                "--status", "OPEN", "--series", "launch-log", "--output", "table");
        assertEquals(0, table.exitCode(), table::getErrorOutput);
        assertTrue(table.getOutput().contains("NEEDS_ATTENTION"), table.getOutput());

        LaunchResult done = launcher.launch("tasks", "done", "--server", server, "--api-key", "ahm_test", TASK_ID);
        assertEquals(0, done.exitCode(), done::getErrorOutput);
        assertEquals("DONE", MAPPER.fromJson(done.getOutput(), TaskJson.class).status());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/tasks/" + TASK_ID + "/complete")));

        LaunchResult dismiss = launcher.launch("tasks", "dismiss", "--server", server, "--api-key", "ahm_test",
                TASK_ID);
        assertEquals(0, dismiss.exitCode(), dismiss::getErrorOutput);
        assertEquals("DISMISSED", MAPPER.fromJson(dismiss.getOutput(), TaskJson.class).status());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/tasks/" + TASK_ID + "/dismiss")));
    }

    @Test
    void agendaSupportsJsonMarkdownAndOutFile(QuarkusMainLauncher launcher, @TempDir Path tempDir) throws Exception {
        String markdownPt = "# Launch Log\n\n## 2026-12-20 (domingo)\n\n"
                + "- [x] 10:00 | X | X_THREAD | Intro | publicado | https://x.test/ahem/1\n"
                + "  - [ ] Publication needs attention: Insufficient credits\n";
        String markdownEn = "# Launch Log\n\n## 2026-12-20 (Sunday)\n\n"
                + "- [x] 10:00 | X | X_THREAD | Intro | published | https://x.test/ahem/1\n";

        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch-log/agenda"))
                .withHeader("Accept", equalTo("application/json"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(agendaBody())));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch-log/agenda"))
                .withHeader("Accept", equalTo("text/markdown"))
                .withQueryParam("lang", equalTo("pt"))
                .willReturn(aResponse().withHeader("Content-Type", "text/markdown").withBody(markdownPt)));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch-log/agenda"))
                .withHeader("Accept", equalTo("text/markdown"))
                .withQueryParam("lang", equalTo("en"))
                .willReturn(aResponse().withHeader("Content-Type", "text/markdown").withBody(markdownEn)));

        LaunchResult json = launcher.launch("agenda", "--server", server, "--api-key", "ahm_test", "launch-log");
        assertEquals(0, json.exitCode(), json::getErrorOutput);
        AgendaJson parsed = MAPPER.fromJson(json.getOutput(), AgendaJson.class);
        assertEquals("launch-log", parsed.seriesSlug());
        assertEquals(1, parsed.days().size());
        assertEquals(1, parsed.days().getFirst().publications().getFirst().tasks().size());

        LaunchResult mdEn = launcher.launch("agenda", "--server", server, "--api-key", "ahm_test",
                "--markdown", "--lang", "en", "launch-log");
        assertEquals(0, mdEn.exitCode(), mdEn::getErrorOutput);
        assertTrue(mdEn.getOutput().contains("## 2026-12-20 (Sunday)"), mdEn.getOutput());
        assertTrue(mdEn.getOutput().contains("published"), mdEn.getOutput());

        Path outFile = tempDir.resolve("nested/AGENDA.md");
        LaunchResult mdFile = launcher.launch("agenda", "--server", server, "--api-key", "ahm_test",
                "--markdown", "--lang", "pt", "--out", outFile.toString(), "launch-log");
        assertEquals(0, mdFile.exitCode(), mdFile::getErrorOutput);
        assertTrue(Files.isRegularFile(outFile));
        assertEquals(markdownPt, Files.readString(outFile, StandardCharsets.UTF_8));
    }

    @Test
    void missingAgendaSeriesExitsWithOne(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/missing/agenda"))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404,"
                                + "\"detail\":\"There is no series missing\","
                                + "\"instance\":\"/api/v1/series/missing/agenda\"}")));

        LaunchResult result = launcher.launch("agenda", "--server", server, "--api-key", "ahm_test", "missing");
        assertEquals(1, result.exitCode());
        assertEquals(404, MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class).status());
    }
}
