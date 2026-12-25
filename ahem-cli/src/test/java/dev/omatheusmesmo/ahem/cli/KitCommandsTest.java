package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import dev.omatheusmesmo.ahem.api.KitImportRequest;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.api.KitScanProblemResponse;
import dev.omatheusmesmo.ahem.kit.KitFiles;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class KitCommandsTest {

    private static final Path ROOT = Path.of("target/kit-fixture");
    private static final JqMapper MAPPER = JqMapper.create();
    private static final String IMPORT_RESPONSE = "{\"created\":[],\"updated\":[],\"skipped\":[],\"scanProblems\":[],\"calendarFindings\":[]}";

    private static WireMockServer wiremock;
    private static String server;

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

    record ScanSeries(String slug, String title, String timezone, Boolean aiGenerated) {
    }

    record ScanAccount(String network, String handle) {
    }

    record ScanMedia(String relativePath, String sha256, String fileName) {
    }

    record ScanItem(int position, String title, String text, List<ScanMedia> media) {
    }

    record ScanPublication(String kitFolder, int folderOrder, String format, String scheduledTime,
            Boolean aiGenerated, List<ScanItem> items) {
    }

    record ScanPost(String kitFolder, int ordinal, String slug, String title, String plannedDate,
            Boolean aiGenerated, List<ScanPublication> publications) {
    }

    record ScanDescriptor(ScanSeries series, List<ScanPost> posts, List<ScanAccount> accounts) {
    }

    record ScanProblem(String kind, String path, String message) {
    }

    record KitScanOutput(ScanDescriptor descriptor, List<ScanProblem> problems) {
    }

    record ErrorOutput(boolean error, int status, String title, String detail) {
    }

    @BeforeEach
    void clean() throws IOException {
        wiremock.resetMappings();
        wiremock.resetRequests();
        deleteRecursively(ROOT);
        Path network = ROOT.resolve("01-hello/01-linkedin-carousel");
        Files.createDirectories(network);
        Files.writeString(network.resolve("post.txt"), "Hello from the kit.");
        Files.writeString(network.resolve("document-title.txt"), "A title");
        Files.writeString(network.resolve("carousel.pdf"), "pdf-bytes");
    }

    @Test
    void kitImportSendsTheCompositionOfTheManifestAndUploadsItsMedia(QuarkusMainLauncher launcher)
            throws IOException {
        Path post = Files.createDirectories(ROOT.resolve("02-composed"));
        Files.writeString(post.resolve("cover.png"), "png-bytes");
        Files.writeString(ROOT.resolve("ahem.json"), """
                {"posts":[{"folder":"02-composed","composition":{"text":"Once","media":["cover.png"],
                "targets":[{"network":"x","media":[]}]}}]}
                """);
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/media")).willReturn(aResponse().withStatus(404)));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/media")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"id\":\"11111111-1111-1111-1111-111111111111\",\"sha256\":\"00\"}")));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/kits/import"))
                .willReturn(aResponse().withStatus(422).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"title\":\"Unprocessable Content\",\"status\":422,\"refused\":[],"
                                + "\"findings\":[{\"postKitFolder\":\"02-composed\",\"severity\":\"ERROR\","
                                + "\"field\":\"text\",\"message\":\"Composition says no.\"}]}")));

        LaunchResult result = launcher.launch("kit", "import", ROOT.toString(), "--server", server, "--api-key",
                "ahm_test");

        assertEquals(5, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getOutput().contains("Composition says no."), result::getOutput);
        wiremock.verify(2, postRequestedFor(urlPathEqualTo("/api/v1/media")));
        wiremock.verify(postRequestedFor(urlPathEqualTo("/api/v1/kits/import"))
                .withRequestBody(containing("\"composition\":{"))
                .withRequestBody(containing("\"text\":\"Once\""))
                .withRequestBody(containing("\"media\":[]")));
    }

    @Test
    void kitScanPrintsTheDescriptorAndSendsNoRequest(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("kit", "scan", ROOT.toString());

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        KitScanOutput output = MAPPER.fromJson(result.getOutput(), KitScanOutput.class);
        assertEquals("kit-fixture", output.descriptor().series().slug());
        assertEquals("Kit fixture", output.descriptor().series().title());
        assertEquals("America/Sao_Paulo", output.descriptor().series().timezone());
        assertEquals(1, output.descriptor().posts().size());
        ScanPost post = output.descriptor().posts().getFirst();
        assertEquals(1, post.ordinal());
        assertEquals("01-hello", post.kitFolder());
        assertEquals(1, post.publications().size());
        ScanPublication publication = post.publications().getFirst();
        assertEquals("LINKEDIN_DOCUMENT", publication.format());
        assertEquals("01-linkedin-carousel", publication.kitFolder());
        assertEquals(1, publication.items().size());
        ScanItem item = publication.items().getFirst();
        assertEquals(1, item.media().size());
        assertEquals("carousel.pdf", item.media().getFirst().fileName());
        assertTrue(item.media().getFirst().sha256().matches("[a-f0-9]{64}"));
        assertTrue(output.problems().isEmpty());
        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void kitImportDryRunSendsTheScannedKitAndUploadsWhatTheServerLacks(QuarkusMainLauncher launcher)
            throws IOException {
        Files.createDirectories(ROOT.resolve("01-hello/02-myspace"));
        String sha256 = KitFiles.sha256(carousel());
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/media")).willReturn(aResponse().withStatus(404)));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/media"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(mediaResponse(sha256))));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/kits/import"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(IMPORT_RESPONSE)));

        LaunchResult result = launcher.launch("kit", "import", ROOT.toString(), "--dry-run", "--server", server,
                "--api-key", "ahm_test");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        KitImportResponse response = MAPPER.fromJson(result.getOutput(), KitImportResponse.class);
        assertEquals("01-hello/02-myspace", response.scanProblems().getFirst().path());
        assertEquals("UNKNOWN_FOLDER", response.scanProblems().getFirst().kind());
        var requests = wiremock.findAll(postRequestedFor(urlPathEqualTo("/api/v1/kits/import")));
        assertEquals(1, requests.size());
        KitImportRequest body = MAPPER.fromJson(requests.getFirst().getBodyAsString(), KitImportRequest.class);
        assertTrue(body.effectiveDryRun());
        assertEquals("kit-fixture", body.descriptor().series().slug());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/media")));
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/api/v1/kits/import-path")));
    }

    @Test
    void kitImportReportsTheFoldersItLeftOut(QuarkusMainLauncher launcher) throws IOException {
        Files.createDirectories(ROOT.resolve("01-hello/02-myspace"));
        Files.createDirectories(ROOT.resolve("01-hello/03-x-post"));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/media"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(mediaResponse(KitFiles.sha256(carousel())))));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/kits/import"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(IMPORT_RESPONSE)));

        LaunchResult scan = launcher.launch("kit", "scan", ROOT.toString());
        LaunchResult result = launcher.launch("kit", "import", ROOT.toString(), "--server", server, "--api-key",
                "ahm_test");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        List<String> scanned = MAPPER.fromJson(scan.getOutput(), KitScanOutput.class).problems().stream()
                .map(ScanProblem::path)
                .toList();
        List<String> reported = MAPPER.fromJson(result.getOutput(), KitImportResponse.class).scanProblems()
                .stream()
                .map(KitScanProblemResponse::path)
                .toList();
        assertEquals(2, scanned.size(), scan::getOutput);
        assertEquals(scanned, reported);
    }

    @Test
    void kitScanReadsTheManifest(QuarkusMainLauncher launcher) throws IOException {
        Files.writeString(ROOT.resolve("ahem.json"), """
                {"series":{"slug":"from-manifest","title":"From the manifest"}}
                """);

        LaunchResult result = launcher.launch("kit", "scan", ROOT.toString());

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertEquals("from-manifest",
                MAPPER.fromJson(result.getOutput(), KitScanOutput.class).descriptor().series().slug());
    }

    @Test
    void kitScanShowsTheAudienceOfYouTubePublicationsOnly(QuarkusMainLauncher launcher) throws IOException {
        Path video = Files.createDirectories(ROOT.resolve("01-hello/02-youtube-short"));
        Files.writeString(video.resolve("title.txt"), "A short");
        Files.writeString(video.resolve("description.txt"), "A description");
        Files.writeString(video.resolve("short.mp4"), "video");
        Files.writeString(ROOT.resolve("ahem.json"), """
                {"posts":[{"folder":"01-hello","publications":[{"folder":"02-youtube-short","madeForKids":false}]}]}
                """);

        LaunchResult json = launcher.launch("kit", "scan", ROOT.toString());
        LaunchResult table = launcher.launch("kit", "scan", ROOT.toString(), "--output", "table");

        assertEquals(0, json.exitCode(), json::getErrorOutput);
        assertEquals(1, json.getOutput().split("\"madeForKids\"\\s*:\\s*false", -1).length - 1, json::getOutput);
        assertEquals(1, json.getOutput().split("\"madeForKids\"", -1).length - 1, json::getOutput);
        assertEquals(0, table.exitCode(), table::getErrorOutput);
        List<String> lines = table.getOutput().lines().filter(line -> line.contains("publication")).toList();
        assertTrue(lines.stream().anyMatch(line -> line.contains("YOUTUBE_SHORT") && line.contains("made-for-kids=false")),
                table::getOutput);
        assertTrue(lines.stream().noneMatch(line -> line.contains("LINKEDIN_DOCUMENT") && line.contains("made-for-kids")),
                table::getOutput);
    }

    @Test
    void kitImportUploadsMissingMediaOnceAndIsIdempotent(QuarkusMainLauncher launcher) throws IOException {
        String sha256 = KitFiles.sha256(carousel());
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/media")).withQueryParam("sha256", equalTo(sha256))
                .willReturn(aResponse().withStatus(404)));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/media"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(mediaResponse(sha256))));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/kits/import"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(IMPORT_RESPONSE)));

        LaunchResult first = launcher.launch("kit", "import", ROOT.toString(), "--server", server, "--api-key",
                "ahm_test");

        assertEquals(0, first.exitCode(), first::getErrorOutput);
        wiremock.verify(1,
                getRequestedFor(urlPathEqualTo("/api/v1/media")).withQueryParam("sha256", equalTo(sha256)));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/media"))
                .withRequestBody(containing("carousel.pdf")));
        var importRequests = wiremock.findAll(postRequestedFor(urlPathEqualTo("/api/v1/kits/import")));
        assertEquals(1, importRequests.size());
        KitImportRequest body = MAPPER.fromJson(importRequests.getFirst().getBodyAsString(), KitImportRequest.class);
        assertEquals("kit-fixture", body.descriptor().series().slug());
        assertEquals("LINKEDIN_DOCUMENT",
                body.descriptor().posts().getFirst().publications().getFirst().format());

        wiremock.resetMappings();
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/media")).withQueryParam("sha256", equalTo(sha256))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(mediaResponse(sha256))));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/kits/import"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(IMPORT_RESPONSE)));

        LaunchResult second = launcher.launch("kit", "import", ROOT.toString(), "--server", server, "--api-key",
                "ahm_test");

        assertEquals(0, second.exitCode(), second::getErrorOutput);
        assertEquals(1, wiremock.findAll(postRequestedFor(urlPathEqualTo("/api/v1/media"))).size());
        assertEquals(2, wiremock.findAll(postRequestedFor(urlPathEqualTo("/api/v1/kits/import"))).size());
    }

    @Test
    void kitImportFailureExitsWithCodeOne(QuarkusMainLauncher launcher) throws IOException {
        String sha256 = KitFiles.sha256(carousel());
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/media"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(mediaResponse(sha256))));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/kits/import"))
                .willReturn(aResponse().withStatus(400).withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"type\":\"about:blank\",\"title\":\"Bad kit\",\"status\":400,"
                                + "\"detail\":\"Invalid descriptor\",\"instance\":\"/api/v1/kits/import\"}")));

        LaunchResult result = launcher.launch("kit", "import", ROOT.toString(), "--server", server, "--api-key",
                "ahm_test");

        assertEquals(1, result.exitCode());
        assertEquals("", result.getOutput());
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertEquals(400, error.status());
        assertEquals("Bad kit", error.title());
    }

    private static Path carousel() {
        return ROOT.resolve("01-hello/01-linkedin-carousel/carousel.pdf");
    }

    private static String mediaResponse(String sha256) {
        return "{\"id\":\"00000000-0000-0000-0000-000000000001\",\"sha256\":\"" + sha256
                + "\",\"originalFilename\":\"carousel.pdf\",\"contentType\":\"application/pdf\",\"sizeBytes\":9,"
                + "\"width\":null,\"height\":null,\"durationMs\":null,\"createdAt\":\"2026-12-20T10:00:00Z\"}";
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (var walk = Files.walk(path)) {
            for (Path candidate : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(candidate);
            }
        }
    }
}
