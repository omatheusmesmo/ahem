package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aMultipart;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainIntegrationTest;
import io.quarkus.test.junit.main.QuarkusMainLauncher;

@QuarkusMainIntegrationTest
class AhemCliIT {

    private static final JqMapper MAPPER = JqMapper.create();

    record Version(String name, String version, String commit, String sourceUrl, String license) {
    }

    record PubItem(String id, String network, String status) {
    }

    record PubPage(List<PubItem> items, String nextCursor) {
    }

    record KitResult(List<Object> created, List<Object> updated, List<Object> skipped) {
    }

    @Test
    void versionPrintsCleanJsonOnStandardOutput(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("version");

        assertEquals(0, result.exitCode());
        String version = MAPPER.fromJson(result.getOutput(), Version.class).version();
        assertTrue(version.matches("\\d+\\.\\d+\\.\\d+(-SNAPSHOT)?"), result::getOutput);
        assertFalse(result.getOutput().contains("\u001b"));
    }

    @Test
    void versionVerbosePrintsSourceUrlCommitAndLicense(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("version", "--verbose");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        Version json = MAPPER.fromJson(result.getOutput(), Version.class);
        assertTrue(json.version().matches("\\d+\\.\\d+\\.\\d+(-SNAPSHOT)?"), result::getOutput);
        assertFalse(json.commit() == null || json.commit().isBlank(), result::getOutput);
        assertEquals("https://github.com/omatheusmesmo/ahem", json.sourceUrl());
        assertEquals("AGPL-3.0-only", json.license());
    }

    @Test
    void unreachableServerExitsWithCodeFour(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("info", "--server", "http://127.0.0.1:1");

        assertEquals(4, result.exitCode());
        assertEquals("", result.getOutput());
    }

    @Test
    void unknownOptionExitsWithCodeTwo(QuarkusMainLauncher launcher) {
        assertEquals(2, launcher.launch("version", "--bogus").exitCode());
    }

    @Test
    void kitImportDryRunAndPubListRunAgainstServer(QuarkusMainLauncher launcher, @TempDir Path kitRoot)
            throws IOException {
        Path network = kitRoot.resolve("01-hello/01-linkedin-carousel");
        Files.createDirectories(network);
        Files.writeString(network.resolve("post.txt"), "Hello from integration test.");
        Files.writeString(network.resolve("document-title.txt"), "Title");
        Files.writeString(network.resolve("carousel.pdf"), "pdf");

        WireMockServer wiremock = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wiremock.start();
        try {
            String server = "http://localhost:" + wiremock.port();
            wiremock.stubFor(get(urlPathEqualTo("/api/v1/media"))
                    .willReturn(aResponse().withHeader("Content-Type", "application/json")
                            .withBody("{\"id\":\"00000000-0000-0000-0000-000000000001\",\"sha256\":\"00\"}")));
            wiremock.stubFor(post(urlPathEqualTo("/api/v1/kits/import"))
                    .willReturn(aResponse().withHeader("Content-Type", "application/json")
                            .withBody("{\"created\":[],\"updated\":[],\"skipped\":[],"
                                    + "\"scanProblems\":[],\"calendarFindings\":[]}")));
            wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications"))
                    .willReturn(aResponse().withHeader("Content-Type", "application/json")
                            .withBody("{\"items\":[{\"id\":\"11111111-1111-1111-1111-111111111111\","
                                    + "\"postId\":null,\"accountId\":null,\"network\":\"linkedin\","
                                    + "\"format\":\"LINKEDIN_DOCUMENT\",\"status\":\"DRAFT\","
                                    + "\"scheduledAt\":null,\"approvedAt\":null,\"publishedAt\":null,"
                                    + "\"externalId\":null,\"permalink\":null,\"failureReason\":null,"
                                    + "\"aiGenerated\":false,\"estimatedCostUsd\":null,\"version\":0,"
                                    + "\"createdAt\":\"2026-12-20T10:00:00Z\",\"updatedAt\":\"2026-12-20T10:00:00Z\","
                                    + "\"items\":[],\"steps\":[],\"allowedActions\":[]}],\"nextCursor\":null}")));

            LaunchResult dryRun = launcher.launch("kit", "import", kitRoot.toString(), "--dry-run",
                    "--server", server, "--api-key", "ahm_test");
            LaunchResult list = launcher.launch("pub", "list", "--server", server, "--api-key", "ahm_test");

            assertEquals(0, dryRun.exitCode(), dryRun::getErrorOutput);
            assertTrue(MAPPER.fromJson(dryRun.getOutput(), KitResult.class).created().isEmpty());
            wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/kits/import")));

            assertEquals(0, list.exitCode(), list::getErrorOutput);
            PubPage page = MAPPER.fromJson(list.getOutput(), PubPage.class);
            assertEquals(1, page.items().size());
            assertEquals("linkedin", page.items().getFirst().network());
            wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/publications")));
        } finally {
            wiremock.stop();
        }
    }

    @Test
    void mediaUploadSendsTheFileAsAMultipartPart(QuarkusMainLauncher launcher, @TempDir Path tempDir)
            throws IOException {
        Path file = tempDir.resolve("clip.mp4");
        Files.writeString(file, "ahem upload body");

        WireMockServer wiremock = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wiremock.start();
        try {
            wiremock.stubFor(post(urlPathEqualTo("/api/v1/media"))
                    .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                            .withBody("{\"id\":\"00000000-0000-0000-0000-000000000001\",\"sha256\":\"00\"}")));

            LaunchResult result = launcher.launch("media", "upload", "--server",
                    "http://localhost:" + wiremock.port(), "--api-key", "ahm_test", file.toString());

            assertEquals(0, result.exitCode(), result::getErrorOutput);
            wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/media"))
                    .withRequestBodyPart(aMultipart("file").withBody(equalTo("ahem upload body")).build()));
        } finally {
            wiremock.stop();
        }
    }

    @Test
    void hashPasswordWithoutATerminalAsksForStdinAndPrintsNothing(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("admin", "hash-password");

        assertEquals(2, result.exitCode());
        assertEquals("", result.getOutput());
        assertTrue(result.getErrorOutput().contains("--stdin"), result::getErrorOutput);
    }

    @Test
    void hashPasswordRefusesAMinimumBelowTwentyBeforeReadingStandardInput(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("admin", "hash-password", "--stdin", "--min-length", "12");

        assertEquals(2, result.exitCode());
        assertEquals("", result.getOutput());
        assertTrue(result.getErrorOutput().contains("--min-length"), result::getErrorOutput);
    }

    @Test
    void sendsProxyCredentialsFromTheConfigurationFile(QuarkusMainLauncher launcher, @TempDir Path dir)
            throws IOException {
        Path secret = Files.writeString(dir.resolve("client-secret"), "it-client-secret\n");
        Path config = Path.of(System.getenv("AHEM_CONFIG"));
        Files.createDirectories(config.getParent());
        Files.writeString(config, """
                {"proxy":{"headers":[{"name":"CF-Access-Client-Secret","file":"%s"}],
                "tokenCommand":{"header":"cf-access-token","command":["/bin/echo","it-proxy-token"]}}}
                """.formatted(secret));
        WireMockServer wiremock = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wiremock.start();
        try {
            String server = "http://localhost:" + wiremock.port();
            wiremock.stubFor(get(urlPathEqualTo("/api/v1/info")).atPriority(9)
                    .willReturn(aResponse().withStatus(302)
                            .withHeader("Location", "https://team.example.com/login?meta=sign-in-jwt")));
            wiremock.stubFor(get(urlPathEqualTo("/api/v1/info")).atPriority(1)
                    .withHeader("CF-Access-Client-Secret", equalTo("it-client-secret"))
                    .withHeader("cf-access-token", equalTo("it-proxy-token"))
                    .willReturn(aResponse().withHeader("Content-Type", "application/json")
                            .withBody("{\"name\":\"ahem\",\"version\":\"1.2.3\"}")));

            LaunchResult accepted = launcher.launch("info", "--verbose", "--server", server, "--api-key",
                    "ahm_test");
            Files.delete(config);
            LaunchResult refused = launcher.launch("info", "--server", server, "--api-key", "ahm_test");

            assertEquals(0, accepted.exitCode(), accepted::getErrorOutput);
            assertFalse(accepted.getErrorOutput().contains("it-client-secret"), accepted::getErrorOutput);
            assertFalse(accepted.getErrorOutput().contains("it-proxy-token"), accepted::getErrorOutput);
            assertEquals(3, refused.exitCode(), refused::getErrorOutput);
            assertTrue(refused.getErrorOutput().contains("sign-in page at https://team.example.com"),
                    refused::getErrorOutput);
            assertFalse(refused.getErrorOutput().contains("sign-in-jwt"), refused::getErrorOutput);
        } finally {
            wiremock.stop();
            Files.deleteIfExists(config);
        }
    }

    @Test
    void composeDryRunReadsAFileAndReportsTheFindings(QuarkusMainLauncher launcher, @TempDir Path dir)
            throws IOException {
        String postId = "11111111-1111-1111-1111-111111111111";
        String accountId = "22222222-2222-2222-2222-222222222222";
        Path composition = Files.writeString(dir.resolve("composition.json"),
                "{\"body\":\"Too long\",\"targets\":[{\"accountId\":\"" + accountId + "\"}]}");
        WireMockServer wiremock = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wiremock.start();
        try {
            String server = "http://localhost:" + wiremock.port();
            wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch/posts")).atPriority(9)
                    .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[]")));
            wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch/posts")).atPriority(1)
                    .withQueryParam("page", equalTo("0"))
                    .willReturn(aResponse().withHeader("Content-Type", "application/json")
                            .withBody("[{\"id\":\"" + postId + "\",\"seriesId\":\"" + postId
                                    + "\",\"ordinal\":1,\"slug\":\"intro\",\"title\":\"Intro\"}]")));
            wiremock.stubFor(post(urlPathEqualTo("/api/v1/posts/" + postId + "/composition/preview"))
                    .willReturn(aResponse().withHeader("Content-Type", "application/json")
                            .withBody("{\"publications\":[],\"findings\":[{\"severity\":\"ERROR\","
                                    + "\"accountId\":\"" + accountId + "\",\"field\":\"text\",\"limit\":280,"
                                    + "\"found\":300,\"excess\":20,\"message\":\"Too long: 300 of 280.\"}]}")));

            LaunchResult result = launcher.launch("post", "compose", "launch/intro", "--dry-run", "--file",
                    composition.toString(), "--server", server, "--api-key", "ahm_test");

            assertEquals(5, result.exitCode(), result::getErrorOutput);
            assertTrue(result.getOutput().contains("Too long: 300 of 280."), result::getOutput);
        } finally {
            wiremock.stop();
        }
    }

    @Test
    void serverProblemIsPrintedWithItsDetailAndWithoutStackTrace(QuarkusMainLauncher launcher) {
        String publicationId = "11111111-1111-1111-1111-111111111111";
        WireMockServer wiremock = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wiremock.start();
        try {
            String server = "http://localhost:" + wiremock.port();
            wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications/" + publicationId))
                    .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/problem+json")
                            .withBody("{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404,"
                                    + "\"detail\":\"There is no publication " + publicationId + "\","
                                    + "\"instance\":\"/api/v1/publications/" + publicationId + "\"}")));

            LaunchResult result = launcher.launch("pub", "get", publicationId, "--server", server,
                    "--api-key", "ahm_test");

            assertEquals(1, result.exitCode(), result::getErrorOutput);
            String stderr = result.getErrorOutput();
            assertTrue(stderr.contains("Not Found"), () -> stderr);
            assertTrue(stderr.contains("There is no publication " + publicationId), () -> stderr);
            assertTrue(stderr.contains("/api/v1/publications/" + publicationId), () -> stderr);
            assertFalse(stderr.contains("Exception"), () -> stderr);
            assertFalse(stderr.contains("\tat "), () -> stderr);
        } finally {
            wiremock.stop();
        }
    }

    @Test
    void skillInstallsFromTheBinaryIntoATemporaryDirectory(QuarkusMainLauncher launcher, @TempDir Path dir)
            throws IOException {
        LaunchResult installed = launcher.launch("skill", "install", "--dir", dir.toString());
        LaunchResult again = launcher.launch("skill", "install", "--dir", dir.toString());

        assertEquals(0, installed.exitCode(), installed::getErrorOutput);
        assertEquals(0, again.exitCode(), again::getErrorOutput);
        assertTrue(again.getOutput().contains("unchanged"), again::getOutput);
        assertTrue(Files.readString(dir.resolve("ahem/SKILL.md")).contains("name: ahem"));
        for (String reference : List.of("cli.md", "mcp.md", "kit.md")) {
            assertTrue(Files.size(dir.resolve("ahem/references").resolve(reference)) > 0, reference);
        }
    }
}
