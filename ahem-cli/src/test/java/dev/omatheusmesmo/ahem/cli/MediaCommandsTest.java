package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aMultipart;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.binaryEqualTo;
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
import java.util.Random;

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
class MediaCommandsTest {

    private static final JqMapper MAPPER = JqMapper.create();
    private static final String ASSET_ID = "3f2504e0-4f89-11d3-9a0c-0305e82c3301";
    private static final String SECOND_ID = "6ba7b810-9dad-11d1-80b4-00c04fd430c8";

    private static WireMockServer wiremock;
    private static String server;

    record MediaAsset(String id, String sha256, String originalFilename, String contentType, long sizeBytes,
            Integer width, Integer height, Long durationMs, String createdAt) {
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

    private static String mediaBody(String id, String filename) {
        return "{\"id\":\"" + id + "\",\"sha256\":\"abc123\",\"originalFilename\":\"" + filename + "\","
                + "\"contentType\":\"text/plain\",\"sizeBytes\":16,\"width\":null,\"height\":null,"
                + "\"durationMs\":null,\"createdAt\":\"2026-12-20T10:00:00Z\"}";
    }

    @Test
    void uploadStreamsTheFileAndPrintsTheAsset(QuarkusMainLauncher launcher, @TempDir Path tempDir)
            throws IOException {
        Path file = tempDir.resolve("clip.txt");
        Files.writeString(file, "ahem upload body");
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/media"))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .withRequestBody(containing("ahem upload body"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody(mediaBody(ASSET_ID, "clip.txt"))));

        LaunchResult result = launcher.launch("media", "upload", "--server", server, "--api-key", "ahm_test",
                file.toString());

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        MediaAsset asset = MAPPER.fromJson(result.getOutput(), MediaAsset.class);
        assertEquals(ASSET_ID, asset.id());
        assertEquals("abc123", asset.sha256());
        assertEquals("clip.txt", asset.originalFilename());
        assertEquals("text/plain", asset.contentType());
        assertEquals(16L, asset.sizeBytes());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/media"))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .withRequestBody(containing("ahem upload body")));
    }

    @Test
    void uploadSendsEveryByteOfABinaryFileInOneFilePart(QuarkusMainLauncher launcher, @TempDir Path tempDir)
            throws IOException {
        byte[] content = new byte[3 * 1024 * 1024];
        new Random(456).nextBytes(content);
        Path file = tempDir.resolve("clip \"final\".mp4");
        Files.write(file, content);
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/media")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(mediaBody(ASSET_ID, "clip.mp4"))));

        LaunchResult result = launcher.launch("media", "upload", "--server", server, "--api-key", "ahm_test",
                file.toString());

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertEquals("", result.getErrorOutput());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/media"))
                .withHeader("Content-Type", containing("multipart/form-data; boundary="))
                .withRequestBodyPart(aMultipart("file")
                        .withHeader("Content-Disposition", containing("filename=\"clip %22final%22.mp4\""))
                        .withBody(binaryEqualTo(content))
                        .build()));
    }

    @Test
    void uploadPrintsAListForSeveralFiles(QuarkusMainLauncher launcher, @TempDir Path tempDir) throws IOException {
        Path first = tempDir.resolve("first.txt");
        Path second = tempDir.resolve("second.txt");
        Files.writeString(first, "first content");
        Files.writeString(second, "second content");
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/media")).withRequestBody(containing("first content"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(mediaBody(ASSET_ID, "first.txt"))));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/media")).withRequestBody(containing("second content"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(mediaBody(SECOND_ID, "second.txt"))));

        LaunchResult result = launcher.launch("media", "upload", "--server", server, "--api-key", "ahm_test",
                first.toString(), second.toString());

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        MediaAsset[] assets = MAPPER.fromJson(result.getOutput(), MediaAsset[].class);
        assertEquals(2, assets.length);
        assertEquals(ASSET_ID, assets[0].id());
        assertEquals(SECOND_ID, assets[1].id());
        wiremock.verify(2, postRequestedFor(urlPathEqualTo("/api/v1/media")));
    }

    @Test
    void uploadRejectsAMissingFileWithoutARequest(QuarkusMainLauncher launcher, @TempDir Path tempDir) {
        Path missing = tempDir.resolve("missing.txt");

        LaunchResult result = launcher.launch("media", "upload", "--server", server, "--api-key", "ahm_test",
                missing.toString());

        assertEquals(2, result.exitCode());
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertEquals("Usage error", error.title());
        assertTrue(error.detail().contains("Not a regular file"), result::getErrorOutput);
        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void uploadReportsAServerProblem(QuarkusMainLauncher launcher, @TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("clip.txt");
        Files.writeString(file, "ahem upload body");
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/media")).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/problem+json").withBody(
                        "{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404,"
                                + "\"detail\":\"No such endpoint\",\"instance\":\"/api/v1/media\"}")));

        LaunchResult result = launcher.launch("media", "upload", "--server", server, "--api-key", "ahm_test",
                file.toString());

        assertEquals(1, result.exitCode());
        assertEquals("", result.getOutput());
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertTrue(error.error());
        assertEquals(404, error.status());
        assertEquals("Not Found", error.title());
    }

    @Test
    void getPrintsTheAsset(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/media/" + ASSET_ID))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(mediaBody(ASSET_ID, "clip.txt"))));

        LaunchResult result = launcher.launch("media", "get", "--server", server, "--api-key", "ahm_test", ASSET_ID);

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        MediaAsset asset = MAPPER.fromJson(result.getOutput(), MediaAsset.class);
        assertEquals(ASSET_ID, asset.id());
        assertEquals("clip.txt", asset.originalFilename());
        assertEquals("2026-12-20T10:00:00Z", asset.createdAt());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/media/" + ASSET_ID))
                .withHeader("Authorization", equalTo("Bearer ahm_test")));
    }

    @Test
    void getRejectsAnInvalidIdWithoutARequest(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("media", "get", "--server", server, "--api-key", "ahm_test", "not-a-uuid");

        assertEquals(2, result.exitCode());
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertEquals("Usage error", error.title());
        assertTrue(error.detail().contains("Invalid media asset id"), result::getErrorOutput);
        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void getReportsAServerProblem(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/media/" + ASSET_ID)).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/problem+json").withBody(
                        "{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404,"
                                + "\"detail\":\"There is no media asset\",\"instance\":\"/api/v1/media/" + ASSET_ID
                                + "\"}")));

        LaunchResult result = launcher.launch("media", "get", "--server", server, "--api-key", "ahm_test", ASSET_ID);

        assertEquals(1, result.exitCode());
        assertEquals("", result.getOutput());
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertTrue(error.error());
        assertEquals(404, error.status());
        assertEquals("Not Found", error.title());
    }

    @Test
    void listPrintsPagedMediaAssets(QuarkusMainLauncher launcher) {
        String body = "[" + mediaBody(ASSET_ID, "first.txt") + "," + mediaBody(SECOND_ID, "second.txt") + "]";
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/media/list"))
                .withQueryParam("page", equalTo("1"))
                .withQueryParam("size", equalTo("5"))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(body)));

        LaunchResult result = launcher.launch("media", "list", "--server", server, "--api-key", "ahm_test",
                "--page", "1", "--size", "5");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        MediaAsset[] assets = MAPPER.fromJson(result.getOutput(), MediaAsset[].class);
        assertEquals(2, assets.length);
        assertEquals(ASSET_ID, assets[0].id());
        assertEquals("first.txt", assets[0].originalFilename());
        assertEquals(SECOND_ID, assets[1].id());
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/media/list"))
                .withQueryParam("page", equalTo("1"))
                .withQueryParam("size", equalTo("5"))
                .withHeader("Authorization", equalTo("Bearer ahm_test")));
    }

    @Test
    void listReportsAServerProblem(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/media/list")).willReturn(aResponse().withStatus(500)
                .withHeader("Content-Type", "application/problem+json").withBody(
                        "{\"type\":\"about:blank\",\"title\":\"Internal Server Error\",\"status\":500,"
                                + "\"detail\":\"Database unavailable\",\"instance\":\"/api/v1/media/list\"}")));

        LaunchResult result = launcher.launch("media", "list", "--server", server, "--api-key", "ahm_test");

        assertEquals(1, result.exitCode());
        assertEquals("", result.getOutput());
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertTrue(error.error());
        assertEquals(500, error.status());
        assertEquals("Internal Server Error", error.title());
    }
}
