package dev.omatheusmesmo.ahem.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

import dev.omatheusmesmo.ahem.api.BulkApproveRequest;
import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.api.PublicationScheduleRequest;
import dev.omatheusmesmo.ahem.api.PublicationUpdateRequest;
import dev.omatheusmesmo.ahem.api.ReviewedPublication;
import dev.omatheusmesmo.ahem.api.YouTubeNotice;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class PubCommandsTest {

    private static final JqMapper MAPPER = JqMapper.create();
    private static final String PUB_ID = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String SECOND_PUB_ID = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
    private static final String ACCOUNT_ID = "cccccccc-cccc-cccc-cccc-cccccccccccc";
    private static final String MEDIA_ID = "dddddddd-dddd-dddd-dddd-dddddddddddd";

    private static WireMockServer wiremock;
    private static String server;

    record Pub(String id, String network, String format, String status, String scheduledAt, boolean aiGenerated,
            long version) {
    }

    record PubPage(List<Pub> items, String nextCursor) {
    }

    record Audience(Boolean madeForKids) {
    }

    record BulkApproved(List<String> approvedIds, int count) {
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

    private static String pubJson(String id, String status, boolean aiGenerated, long version, String text) {
        return "{\"id\":\"" + id + "\",\"postId\":null,\"accountId\":\"" + ACCOUNT_ID + "\","
                + "\"network\":\"linkedin\",\"format\":\"LINKEDIN_DOCUMENT\",\"status\":\"" + status + "\","
                + "\"scheduledAt\":\"2026-12-20T12:00:00Z\",\"approvedAt\":null,\"publishedAt\":null,"
                + "\"externalId\":null,\"permalink\":null,\"failureReason\":null,\"aiGenerated\":" + aiGenerated
                + ",\"estimatedCostUsd\":null,\"version\":" + version
                + ",\"createdAt\":\"2026-12-20T10:00:00Z\",\"updatedAt\":\"2026-12-20T10:00:00Z\","
                + "\"items\":[{\"id\":\"eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee\",\"position\":0,\"title\":\"Title\","
                + "\"text\":\"" + text + "\",\"media\":[]}],"
                + "\"steps\":[],\"allowedActions\":[\"approve\"]}";
    }

    private static String youTubeJson(String id, String status, Boolean madeForKids) {
        return pubJson(id, status, false, 2, "Short")
                .replace("\"network\":\"linkedin\",\"format\":\"LINKEDIN_DOCUMENT\"",
                        "\"network\":\"YOUTUBE\",\"format\":\"YOUTUBE_SHORT\",\"madeForKids\":" + madeForKids);
    }

    private static void stubPublication(String id, String body) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications/" + id))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(body)));
    }

    private static void stubAction(String id, String action, String body) {
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/publications/" + id + "/" + action))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(body)));
    }

    private static LaunchResult launchPub(QuarkusMainLauncher launcher, String... arguments) {
        List<String> all = new ArrayList<>(List.of("pub"));
        all.addAll(List.of(arguments));
        all.addAll(List.of("--server", server, "--api-key", "ahm_test"));
        return launcher.launch(all.toArray(String[]::new));
    }

    @Test
    void approveShowsTheYouTubeNoticeAndNeedsTheMadeForKidsValueWithoutATerminal(QuarkusMainLauncher launcher) {
        stubPublication(PUB_ID, youTubeJson(PUB_ID, "SCHEDULED", false));
        stubAction(PUB_ID, "approve", youTubeJson(PUB_ID, "APPROVED", false));

        LaunchResult missing = launchPub(launcher, "approve", PUB_ID, "--yes");
        LaunchResult different = launchPub(launcher, "approve", PUB_ID, "--yes", "--made-for-kids", "true");

        assertEquals(2, missing.exitCode(), missing::getErrorOutput);
        assertTrue(missing.getErrorOutput().contains(YouTubeNotice.UPLOAD), missing::getErrorOutput);
        assertTrue(missing.getErrorOutput().contains("made-for-kids=false"), missing::getErrorOutput);
        assertTrue(missing.getErrorOutput().contains("pass --made-for-kids"), missing::getErrorOutput);
        assertEquals(2, different.exitCode(), different::getErrorOutput);
        assertTrue(different.getErrorOutput().contains("does not match"), different::getErrorOutput);
        wiremock.verify(0, postRequestedFor(anyUrl()));

        LaunchResult stated = launchPub(launcher, "approve", PUB_ID, "--yes", "--made-for-kids", "false");

        assertEquals(0, stated.exitCode(), stated::getErrorOutput);
        assertTrue(stated.getErrorOutput().contains(YouTubeNotice.UPLOAD), stated::getErrorOutput);
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/approve")));
    }

    @Test
    void approveChecksEveryYouTubePublicationOfTheSelection(QuarkusMainLauncher launcher) {
        stubPublication(PUB_ID, pubJson(PUB_ID, "SCHEDULED", false, 2, "Body"));
        stubPublication(SECOND_PUB_ID, youTubeJson(SECOND_PUB_ID, "SCHEDULED", null));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/publications/approve"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"approvedIds\":[\"" + PUB_ID + "\",\"" + SECOND_PUB_ID + "\"],\"count\":2}")));

        LaunchResult missing = launchPub(launcher, "approve", PUB_ID, SECOND_PUB_ID, "--yes");

        assertEquals(2, missing.exitCode(), missing::getErrorOutput);
        assertTrue(missing.getErrorOutput().contains(YouTubeNotice.UPLOAD), missing::getErrorOutput);
        assertTrue(missing.getErrorOutput().contains("set it in YouTube Studio"), missing::getErrorOutput);
        wiremock.verify(0, postRequestedFor(anyUrl()));

        LaunchResult stated = launchPub(launcher, "approve", PUB_ID, SECOND_PUB_ID, "--yes", "--made-for-kids",
                "unset");

        assertEquals(0, stated.exitCode(), stated::getErrorOutput);
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/publications/approve")));
    }

    @Test
    void scheduleWithApproveOfAYouTubePublicationNeedsTheMadeForKidsValue(QuarkusMainLauncher launcher) {
        stubPublication(PUB_ID, youTubeJson(PUB_ID, "DRAFT", true));
        stubAction(PUB_ID, "schedule", youTubeJson(PUB_ID, "APPROVED", true));

        LaunchResult missing = launchPub(launcher, "schedule", PUB_ID, "--at", "2031-01-01T12:00:00Z", "--approve",
                "--yes");

        assertEquals(2, missing.exitCode(), missing::getErrorOutput);
        assertTrue(missing.getErrorOutput().contains(YouTubeNotice.UPLOAD), missing::getErrorOutput);
        wiremock.verify(0, postRequestedFor(anyUrl()));

        LaunchResult stated = launchPub(launcher, "schedule", PUB_ID, "--at", "2031-01-01T12:00:00Z", "--approve",
                "--yes", "--made-for-kids", "true");

        assertEquals(0, stated.exitCode(), stated::getErrorOutput);
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/schedule")));
    }

    @Test
    void invalidOrMisplacedMadeForKidsSendsNothing(QuarkusMainLauncher launcher) {
        LaunchResult invalid = launchPub(launcher, "approve", PUB_ID, "--yes", "--made-for-kids", "maybe");
        LaunchResult misplaced = launchPub(launcher, "schedule", PUB_ID, "--at", "2031-01-01T12:00:00Z",
                "--made-for-kids", "false");

        assertEquals(2, invalid.exitCode(), invalid::getErrorOutput);
        assertEquals(2, misplaced.exitCode(), misplaced::getErrorOutput);
        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void listShowsThePostLinkInItsTable(QuarkusMainLauncher launcher) {
        String link = "https://www.linkedin.com/feed/update/urn:li:share:1";
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[" + pubJson(PUB_ID, "PUBLISHED", false, 2, "Hello")
                                .replace("\"permalink\":null", "\"permalink\":\"" + link + "\"")
                                + "],\"nextCursor\":null}")));

        LaunchResult table = launcher.launch("pub", "list", "--server", server, "--api-key", "ahm_test",
                "--output", "table");

        assertEquals(0, table.exitCode(), table::getErrorOutput);
        assertTrue(table.getOutput().contains("permalink"), table::getOutput);
        assertTrue(table.getOutput().contains(link), table::getOutput);
    }

    @Test
    void listFullAsksForTheReviewViewAndShowsTheWholeText(QuarkusMainLauncher launcher) {
        String text = "A text that the plain table never shows";
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications"))
                .withQueryParam("view", equalTo("review"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[" + pubJson(PUB_ID, "SCHEDULED", false, 2, text).replace(
                                "\"media\":[]", "\"media\":[{\"mediaAssetId\":\"" + MEDIA_ID
                                        + "\",\"position\":0,\"role\":\"PRIMARY\",\"altText\":\"A chart\"}]")
                                + "],\"nextCursor\":\"next-page\"}")));

        LaunchResult json = launchPub(launcher, "list", "--full");
        LaunchResult table = launchPub(launcher, "list", "--full", "--output", "table");

        assertEquals(0, json.exitCode(), json::getErrorOutput);
        assertTrue(json.getOutput().contains(text), json::getOutput);
        assertEquals(0, table.exitCode(), table::getErrorOutput);
        assertTrue(table.getOutput().contains(text), table::getOutput);
        assertTrue(table.getOutput().contains("PRIMARY " + MEDIA_ID + " (A chart)"), table::getOutput);
        assertTrue(table.getOutput().contains("next-page"), table::getOutput);
    }

    @Test
    void getAndListFullShowTheAudienceOfAYouTubePublicationOnly(QuarkusMainLauncher launcher) {
        stubPublication(PUB_ID, youTubeJson(PUB_ID, "SCHEDULED", false));
        stubPublication(SECOND_PUB_ID, pubJson(SECOND_PUB_ID, "SCHEDULED", false, 2, "Body"));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[" + youTubeJson(PUB_ID, "SCHEDULED", null) + ","
                                + pubJson(SECOND_PUB_ID, "SCHEDULED", false, 2, "Body")
                                + "],\"nextCursor\":null}")));

        LaunchResult json = launchPub(launcher, "get", PUB_ID);
        LaunchResult table = launchPub(launcher, "get", PUB_ID, "--output", "table");
        LaunchResult listJson = launchPub(launcher, "list", "--full");
        LaunchResult listTable = launchPub(launcher, "list", "--full", "--output", "table");
        LaunchResult otherJson = launchPub(launcher, "get", SECOND_PUB_ID);
        LaunchResult otherTable = launchPub(launcher, "get", SECOND_PUB_ID, "--output", "table");

        assertEquals(Boolean.FALSE, MAPPER.fromJson(json.getOutput(), Audience.class).madeForKids());
        assertEquals(List.of("false"), audienceValues(table));
        assertEquals(1, occurrences(listJson.getOutput(), "\"madeForKids\""), listJson::getOutput);
        assertEquals(List.of("unset"), audienceValues(listTable));
        assertEquals(0, otherJson.exitCode(), otherJson::getErrorOutput);
        assertEquals(0, occurrences(otherJson.getOutput(), "madeForKids"), otherJson::getOutput);
        assertEquals(0, otherTable.exitCode(), otherTable::getErrorOutput);
        assertEquals(List.of(), audienceValues(otherTable));
    }

    private static List<String> audienceValues(LaunchResult table) {
        return table.getOutput().lines()
                .filter(line -> line.contains("madeForKids"))
                .map(line -> line.substring(line.indexOf("madeForKids") + "madeForKids".length())
                        .replaceAll("[^a-z]", ""))
                .toList();
    }

    private static int occurrences(String text, String part) {
        return (text.length() - text.replace(part, "").length()) / part.length();
    }

    private static String seriesJson(String slug, String timezone) {
        return "{\"id\":\"ffffffff-ffff-ffff-ffff-ffffffffffff\",\"slug\":\"" + slug
                + "\",\"title\":\"Launch\",\"timezone\":\"" + timezone + "\"}";
    }

    private static void stubProblem(String method, String path, int status, String title) {
        String body = "{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":" + status
                + ",\"detail\":\"Failed\",\"instance\":\"" + path + "\"}";
        var mapping = "POST".equals(method) ? post(urlPathEqualTo(path))
                : "PATCH".equals(method) ? patch(urlPathEqualTo(path)) : get(urlPathEqualTo(path));
        wiremock.stubFor(mapping.willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/problem+json").withBody(body)));
    }

    @Test
    void listUsesSeriesTimezoneInTableAndOffsetInJson(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch-log"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(seriesJson("launch-log", "America/Sao_Paulo"))));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications"))
                .withQueryParam("status", equalTo("SCHEDULED"))
                .withQueryParam("network", equalTo("linkedin"))
                .withQueryParam("series", equalTo("launch-log"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[" + pubJson(PUB_ID, "SCHEDULED", true, 2, "Hello")
                                + "],\"nextCursor\":null}")));

        LaunchResult json = launcher.launch("pub", "list", "--server", server, "--api-key", "ahm_test",
                "--status", "SCHEDULED", "--network", "linkedin", "--series", "launch-log");
        LaunchResult table = launcher.launch("pub", "list", "--server", server, "--api-key", "ahm_test",
                "--status", "SCHEDULED", "--network", "linkedin", "--series", "launch-log", "--output", "table");

        assertEquals(0, json.exitCode(), json::getErrorOutput);
        PubPage page = MAPPER.fromJson(json.getOutput(), PubPage.class);
        assertEquals(1, page.items().size());
        assertEquals("2026-12-20T09:00:00-03:00", page.items().getFirst().scheduledAt());
        assertTrue(page.items().getFirst().aiGenerated());

        assertEquals(0, table.exitCode(), table::getErrorOutput);
        assertTrue(table.getOutput().contains("2026-12-20 09:00"), table::getOutput);
        assertTrue(table.getOutput().contains("yes"), table::getOutput);
    }

    @Test
    void listFailureExitsWithOne(QuarkusMainLauncher launcher) {
        stubProblem("GET", "/api/v1/publications", 500, "Internal Server Error");

        LaunchResult result = launcher.launch("pub", "list", "--server", server, "--api-key", "ahm_test");

        assertEquals(1, result.exitCode());
        assertEquals(500, MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class).status());
    }

    @Test
    void getShowsAiGeneratedFlagAndHandlesFailure(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications/" + PUB_ID))
                .withHeader("Authorization", equalTo("Bearer ahm_test"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(pubJson(PUB_ID, "DRAFT", true, 1, "Body"))));

        LaunchResult json = launcher.launch("pub", "get", "--server", server, "--api-key", "ahm_test", PUB_ID);
        LaunchResult table = launcher.launch("pub", "get", "--server", server, "--api-key", "ahm_test",
                "--output", "table", PUB_ID);

        assertEquals(0, json.exitCode(), json::getErrorOutput);
        Pub pub = MAPPER.fromJson(json.getOutput(), Pub.class);
        assertTrue(pub.aiGenerated());
        assertEquals(0, table.exitCode(), table::getErrorOutput);
        assertTrue(table.getOutput().contains("aiGenerated"), table::getOutput);
        assertTrue(table.getOutput().contains("yes"), table::getOutput);

        stubProblem("GET", "/api/v1/publications/" + SECOND_PUB_ID, 404, "Not Found");
        assertEquals(1, launcher.launch("pub", "get", "--server", server, "--api-key", "ahm_test", SECOND_PUB_ID)
                .exitCode());
    }

    @Test
    void createUploadsMediaAndSendsAiGeneratedFlag(QuarkusMainLauncher launcher, @TempDir Path dir)
            throws IOException {
        Path text = dir.resolve("post.txt");
        Path title = dir.resolve("title.txt");
        Path media = dir.resolve("doc.pdf");
        Files.writeString(text, "Hello world");
        Files.writeString(title, "My title\n");
        Files.writeString(media, "pdf-content");

        wiremock.stubFor(post(urlPathEqualTo("/api/v1/media"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"" + MEDIA_ID + "\",\"sha256\":\"abc\",\"originalFilename\":\"doc.pdf\","
                                + "\"contentType\":\"application/pdf\",\"sizeBytes\":11,\"width\":null,"
                                + "\"height\":null,\"durationMs\":null,\"createdAt\":\"2026-12-20T10:00:00Z\"}")));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/publications"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody(pubJson(PUB_ID, "DRAFT", true, 0, "Hello world"))));

        LaunchResult result = launcher.launch("pub", "create", "--server", server, "--api-key", "ahm_test",
                "--account", ACCOUNT_ID, "--format", "linkedin_document", "--text-file", text.toString(),
                "--title-file", title.toString(), "--media", media.toString(), "--ai-generated");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        Pub created = MAPPER.fromJson(result.getOutput(), Pub.class);
        assertTrue(created.aiGenerated());
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/media"))
                .withRequestBody(containing("doc.pdf")));
        var requests = wiremock.findAll(postRequestedFor(urlPathEqualTo("/api/v1/publications")));
        assertEquals(1, requests.size());
        PublicationCreateRequest body = MAPPER.fromJson(requests.getFirst().getBodyAsString(),
                PublicationCreateRequest.class);
        assertEquals("LINKEDIN_DOCUMENT", body.format());
        assertTrue(body.effectiveAiGenerated());
        assertEquals("My title", body.items().getFirst().title());
        assertEquals("Hello world", body.items().getFirst().text());
        assertEquals(MEDIA_ID, body.items().getFirst().media().getFirst().mediaAssetId().toString());

        stubProblem("POST", "/api/v1/publications", 400, "Bad Request");
        assertEquals(1, launcher.launch("pub", "create", "--server", server, "--api-key", "ahm_test",
                "--account", ACCOUNT_ID, "--format", "X_THREAD", "--text-file", text.toString()).exitCode());
    }

    @Test
    void createSendsOneAltTextForEachImageOfALinkedInPost(QuarkusMainLauncher launcher, @TempDir Path dir)
            throws IOException {
        Path text = dir.resolve("post.txt");
        Path first = dir.resolve("first.png");
        Path second = dir.resolve("second.png");
        Path firstAlt = dir.resolve("first.txt");
        Path secondAlt = dir.resolve("second.txt");
        Files.writeString(text, "Two images");
        Files.writeString(first, "png-1");
        Files.writeString(second, "png-2");
        Files.writeString(firstAlt, "First alt\n");
        Files.writeString(secondAlt, "Second alt\n");
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/media"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"" + MEDIA_ID + "\",\"sha256\":\"abc\",\"originalFilename\":\"first.png\","
                                + "\"contentType\":\"image/png\",\"sizeBytes\":5,\"width\":1,"
                                + "\"height\":1,\"durationMs\":null,\"createdAt\":\"2026-12-20T10:00:00Z\"}")));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/publications"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody(pubJson(PUB_ID, "DRAFT", false, 0, "Two images"))));

        LaunchResult result = launcher.launch("pub", "create", "--server", server, "--api-key", "ahm_test",
                "--account", ACCOUNT_ID, "--format", "linkedin_post", "--text-file", text.toString(),
                "--media", first + "," + second, "--alt-text-file", firstAlt + "," + secondAlt);

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        PublicationCreateRequest body = MAPPER.fromJson(
                wiremock.findAll(postRequestedFor(urlPathEqualTo("/api/v1/publications"))).getFirst()
                        .getBodyAsString(),
                PublicationCreateRequest.class);
        assertEquals("LINKEDIN_POST", body.format());
        assertNull(body.items().getFirst().altText());
        assertEquals("First alt", body.items().getFirst().media().get(0).altText());
        assertEquals("Second alt", body.items().getFirst().media().get(1).altText());

        assertEquals(2, launcher.launch("pub", "create", "--server", server, "--api-key", "ahm_test",
                "--account", ACCOUNT_ID, "--format", "linkedin_post", "--text-file", text.toString(),
                "--media", first.toString(), "--alt-text-file", firstAlt + "," + secondAlt).exitCode());
    }

    @Test
    void setUpdatesAiGeneratedWithIfMatchAndHandlesFailure(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications/" + PUB_ID))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(pubJson(PUB_ID, "DRAFT", false, 3, "Body"))));
        wiremock.stubFor(patch(urlPathEqualTo("/api/v1/publications/" + PUB_ID))
                .withHeader("If-Match", equalTo("\"3\""))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(pubJson(PUB_ID, "DRAFT", true, 4, "Body"))));

        LaunchResult result = launcher.launch("pub", "set", "--server", server, "--api-key", "ahm_test",
                PUB_ID, "--ai-generated", "true");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(MAPPER.fromJson(result.getOutput(), Pub.class).aiGenerated());
        var requests = wiremock.findAll(patchRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID)));
        assertEquals(1, requests.size());
        PublicationUpdateRequest body = MAPPER.fromJson(requests.getFirst().getBodyAsString(),
                PublicationUpdateRequest.class);
        assertEquals(Boolean.TRUE, body.aiGenerated());

        stubProblem("PATCH", "/api/v1/publications/" + PUB_ID, 409, "Conflict");
        assertEquals(1, launcher.launch("pub", "set", "--server", server, "--api-key", "ahm_test",
                PUB_ID, "--ai-generated", "false").exitCode());
    }

    @Test
    void setDeclaresTheAudienceAndRefusesAnythingButTrueOrFalse(QuarkusMainLauncher launcher) {
        stubPublication(PUB_ID, youTubeJson(PUB_ID, "DRAFT", null));
        wiremock.stubFor(patch(urlPathEqualTo("/api/v1/publications/" + PUB_ID))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(youTubeJson(PUB_ID, "DRAFT", false))));

        LaunchResult unset = launchPub(launcher, "set", PUB_ID, "--made-for-kids", "unset");
        LaunchResult nothing = launchPub(launcher, "set", PUB_ID);

        assertEquals(2, unset.exitCode(), unset::getErrorOutput);
        assertEquals(2, nothing.exitCode(), nothing::getErrorOutput);
        wiremock.verify(0, anyRequestedFor(anyUrl()));

        LaunchResult result = launchPub(launcher, "set", PUB_ID, "--made-for-kids", "false");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        PublicationUpdateRequest body = MAPPER.fromJson(wiremock
                .findAll(patchRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID)))
                .getFirst().getBodyAsString(), PublicationUpdateRequest.class);
        assertEquals(Boolean.FALSE, body.madeForKids());
        assertNull(body.aiGenerated());
    }

    @Test
    void scheduleSendsOffsetOrLocalDateTimeAndHandlesFailure(QuarkusMainLauncher launcher) {
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/schedule"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(pubJson(PUB_ID, "SCHEDULED", false, 2, "Body"))));

        LaunchResult local = launcher.launch("pub", "schedule", "--server", server, "--api-key", "ahm_test",
                PUB_ID, "--at", "2026-12-20T09:00", "--zone", "America/Sao_Paulo");

        assertEquals(0, local.exitCode(), local::getErrorOutput);
        var requests = wiremock.findAll(postRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/schedule")));
        assertEquals(1, requests.size());
        PublicationScheduleRequest body = MAPPER.fromJson(requests.getFirst().getBodyAsString(),
                PublicationScheduleRequest.class);
        assertEquals("2026-12-20T09:00", body.localDateTime().toString());
        assertEquals("America/Sao_Paulo", body.zone());
        assertFalse(body.approve());

        stubProblem("POST", "/api/v1/publications/" + PUB_ID + "/schedule", 400, "Bad Request");
        assertEquals(1, launcher.launch("pub", "schedule", "--server", server, "--api-key", "ahm_test",
                PUB_ID, "--at", "2026-12-20T12:00:00Z").exitCode());
    }

    @Test
    void scheduleWithApproveSendsItOnlyWhenConfirmed(QuarkusMainLauncher launcher) {
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications/" + PUB_ID))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(pubJson(PUB_ID, "DRAFT", false, 1, "Body"))));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/schedule"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(pubJson(PUB_ID, "APPROVED", false, 2, "Body"))));

        LaunchResult result = launcher.launch("pub", "schedule", "--server", server, "--api-key", "ahm_test",
                PUB_ID, "--at", "2031-01-01T12:00:00Z", "--approve", "--yes");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("2031-01-01T12:00:00Z"), result::getErrorOutput);
        var requests = wiremock.findAll(postRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/schedule")));
        PublicationScheduleRequest sent = MAPPER.fromJson(requests.getFirst().getBodyAsString(),
                PublicationScheduleRequest.class);
        assertTrue(sent.approve());
        assertEquals(1L, sent.version());
    }

    @Test
    void scheduleWithApproveMovesAnApprovedPublicationAfterShowingItsCurrentTime(QuarkusMainLauncher launcher) {
        stubPublication(PUB_ID, pubJson(PUB_ID, "APPROVED", false, 3, "Body"));
        stubAction(PUB_ID, "schedule", pubJson(PUB_ID, "APPROVED", false, 5, "Body"));

        LaunchResult result = launchPub(launcher, "schedule", PUB_ID, "--at", "2031-01-01T12:00:00Z", "--approve",
                "--yes");

        assertEquals(0, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("approved for 2026-12-20T12:00:00Z"), result::getErrorOutput);
        PublicationScheduleRequest sent = MAPPER.fromJson(wiremock
                .findAll(postRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/schedule")))
                .getFirst().getBodyAsString(), PublicationScheduleRequest.class);
        assertTrue(sent.approve());
        assertEquals(3L, sent.version());
    }

    @Test
    void scheduleWithApproveWithoutTtyNorYesAndForceWithoutApproveSendNothing(QuarkusMainLauncher launcher) {
        LaunchResult unconfirmed = launcher.launch("pub", "schedule", "--server", server, "--api-key", "ahm_test",
                PUB_ID, "--at", "2031-01-01T12:00:00Z", "--approve");
        LaunchResult forced = launcher.launch("pub", "schedule", "--server", server, "--api-key", "ahm_test",
                PUB_ID, "--at", "2031-01-01T12:00:00Z", "--force");

        assertEquals(2, unconfirmed.exitCode());
        assertEquals(2, forced.exitCode());
        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void approveWithoutTtyAndWithoutYesExitsTwoWithoutAnyRequest(QuarkusMainLauncher launcher) {
        LaunchResult result = launcher.launch("pub", "approve", "--server", server, "--api-key", "ahm_test", PUB_ID);

        assertEquals(2, result.exitCode());
        assertEquals("", result.getOutput());
        ErrorOutput error = MAPPER.fromJson(result.getErrorOutput(), ErrorOutput.class);
        assertEquals("Usage error", error.title());
        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void approveWithYesShowsSummaryAndApprovesSingleOrSeries(QuarkusMainLauncher launcher) {
        String longText = "This is a deliberately long publication body that exceeds eighty characters so the preview truncates cleanly.";
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications/" + PUB_ID))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(pubJson(PUB_ID, "SCHEDULED", true, 2, longText))));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/approve"))
                .withQueryParam("force", equalTo("true"))
                .withQueryParam("version", equalTo("2"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(pubJson(PUB_ID, "APPROVED", true, 3, longText))));

        LaunchResult single = launcher.launch("pub", "approve", "--server", server, "--api-key", "ahm_test",
                "--force", "--yes", PUB_ID);

        assertEquals(0, single.exitCode(), single::getErrorOutput);
        assertEquals("APPROVED", MAPPER.fromJson(single.getOutput(), Pub.class).status());
        assertTrue(single.getErrorOutput().contains("linkedin"), single::getErrorOutput);
        assertTrue(single.getErrorOutput().contains("LINKEDIN_DOCUMENT"), single::getErrorOutput);
        assertTrue(single.getErrorOutput().contains("ai=yes"), single::getErrorOutput);
        assertFalse(single.getErrorOutput().contains(YouTubeNotice.UPLOAD), single::getErrorOutput);
        assertTrue(single.getErrorOutput().contains("..."), single::getErrorOutput);
        assertFalse(single.getErrorOutput().contains("truncates cleanly."), single::getErrorOutput);
        assertTrue(single.getErrorOutput().contains("Approved linkedin publication " + PUB_ID), single::getErrorOutput);

        wiremock.stubFor(get(urlPathEqualTo("/api/v1/series/launch-log"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(seriesJson("launch-log", "America/Sao_Paulo"))));
        wiremock.stubFor(get(urlPathEqualTo("/api/v1/publications"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[" + pubJson(PUB_ID, "SCHEDULED", false, 2, "First")
                                + "],\"nextCursor\":null}")));
        wiremock.stubFor(post(urlPathEqualTo("/api/v1/publications/approve"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"approvedIds\":[\"" + PUB_ID + "\"],\"count\":1}")));

        LaunchResult bulk = launcher.launch("pub", "approve", "--server", server, "--api-key", "ahm_test",
                "--series", "launch-log", "--yes");

        assertEquals(0, bulk.exitCode(), bulk::getErrorOutput);
        assertEquals(1, MAPPER.fromJson(bulk.getOutput(), BulkApproved.class).count());
        assertTrue(bulk.getErrorOutput().contains("Approved 1 publication(s)."), bulk::getErrorOutput);
        var bulkRequests = wiremock.findAll(postRequestedFor(urlPathEqualTo("/api/v1/publications/approve")));
        assertEquals(1, bulkRequests.size());
        BulkApproveRequest bulkBody = MAPPER.fromJson(bulkRequests.getFirst().getBodyAsString(),
                BulkApproveRequest.class);
        assertEquals("launch-log", bulkBody.series());
        assertEquals(List.of(new ReviewedPublication(UUID.fromString(PUB_ID), 2L)), bulkBody.reviewed());

        stubProblem("POST", "/api/v1/publications/" + PUB_ID + "/approve", 403, "Forbidden");
        assertEquals(3, launcher.launch("pub", "approve", "--server", server, "--api-key", "ahm_test",
                "--yes", PUB_ID).exitCode());
    }

    @Test
    void publishNowRefusesAPublicationThatNobodyApproved(QuarkusMainLauncher launcher) {
        stubPublication(PUB_ID, pubJson(PUB_ID, "SCHEDULED", false, 2, "Body"));

        LaunchResult result = launchPub(launcher, "publish-now", PUB_ID);

        assertEquals(2, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("ahem pub approve " + PUB_ID), result::getErrorOutput);
        wiremock.verify(0, postRequestedFor(anyUrl()));
    }

    @Test
    void approveTellsTheHumanToLookAgainWhenThePublicationChanged(QuarkusMainLauncher launcher) {
        stubPublication(PUB_ID, pubJson(PUB_ID, "SCHEDULED", false, 2, "Body"));
        String path = "/api/v1/publications/" + PUB_ID + "/approve";
        wiremock.stubFor(post(urlPathEqualTo(path))
                .willReturn(aResponse().withStatus(409)
                        .withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"type\":\"urn:ahem:problem:concurrent-update\","
                                + "\"title\":\"Changed by someone else\",\"status\":409,"
                                + "\"detail\":\"Look at it again, then approve.\",\"instance\":\"" + path + "\"}")));

        LaunchResult result = launchPub(launcher, "approve", PUB_ID, "--yes");

        assertEquals(1, result.exitCode(), result::getErrorOutput);
        assertTrue(result.getErrorOutput().contains("Look at it again"), result::getErrorOutput);
    }

    @Test
    void transitionCommandsSendExpectedRequestsAndReportFailures(QuarkusMainLauncher launcher) {
        String[] actions = { "unapprove", "cancel", "retry", "publish-now" };
        String[] statuses = { "SCHEDULED", "CANCELLED", "APPROVED", "PUBLISHING" };
        stubPublication(PUB_ID, pubJson(PUB_ID, "APPROVED", false, 4, "Body"));
        for (int i = 0; i < actions.length; i++) {
            String path = "/api/v1/publications/" + PUB_ID + "/" + actions[i];
            wiremock.stubFor(post(urlPathEqualTo(path))
                    .willReturn(aResponse().withHeader("Content-Type", "application/json")
                            .withBody(pubJson(PUB_ID, statuses[i], false, 4, "Body"))));

            LaunchResult ok = launcher.launch("pub", actions[i], "--server", server, "--api-key", "ahm_test", PUB_ID);
            assertEquals(0, ok.exitCode(), ok::getErrorOutput);
            assertEquals(statuses[i], MAPPER.fromJson(ok.getOutput(), Pub.class).status());
            wiremock.verify(1, postRequestedFor(urlPathEqualTo(path)));
            if ("publish-now".equals(actions[i])) {
                wiremock.verify(1, postRequestedFor(urlPathEqualTo(path)).withQueryParam("version", equalTo("4")));
                assertTrue(ok.getErrorOutput().contains("Publish now accepted"), ok::getErrorOutput);
                assertTrue(ok.getErrorOutput().contains("ahem pub cancel " + PUB_ID), ok::getErrorOutput);
            }

            stubProblem("POST", path, 409, "Conflict");
            LaunchResult fail = launcher.launch("pub", actions[i], "--server", server, "--api-key", "ahm_test",
                    PUB_ID);
            assertEquals(1, fail.exitCode());
            assertEquals(409, MAPPER.fromJson(fail.getErrorOutput(), ErrorOutput.class).status());
        }
    }
}
