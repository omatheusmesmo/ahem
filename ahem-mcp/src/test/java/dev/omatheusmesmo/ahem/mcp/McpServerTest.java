package dev.omatheusmesmo.ahem.mcp;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import jakarta.inject.Inject;

import org.jboss.logmanager.ExtHandler;
import org.jboss.logmanager.ExtLogRecord;
import org.jboss.logmanager.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import io.quarkiverse.mcp.server.ResourceResponse;
import io.quarkiverse.mcp.server.TextContent;
import io.quarkiverse.mcp.server.TextResourceContents;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.DisabledOnIntegrationTest;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

@QuarkusTest
@ConnectWireMock(restClient = "ahem-api")
class McpServerTest {

    private static final Path MEDIA_ROLE_SOURCE = Path
            .of("../ahem-server/src/main/java/dev/omatheusmesmo/ahem/domain/MediaRole.java");
    private static final String TEST_KEY = "ahm_mcp_test_key";
    private static final UUID ACCOUNT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID PUB_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @TestHTTPResource("/")
    URI baseUri;

    WireMock wiremock;

    @Inject
    McpAuthFilter authFilter;

    @BeforeEach
    void reset() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @Test
    void rejectionBodyEscapesControlCharactersThatHttpItselfWouldRefuse() {
        String path = "/mcp/a\"b\\c\u0001\nd";

        String body = authFilter.problemJson(path);

        assertTrue(body.chars().noneMatch(character -> character < ' '), "unescaped control character in " + body);
        assertEquals(path, new JsonObject(body).getString("instance"));
    }

    @Test
    void exposesProtectedResourceMetadataAndRejectsMissingOrInvalidBearerTokenWith401() throws Exception {
        HttpClient http = HttpClient.newHttpClient();
        HttpRequest metadataRequest = HttpRequest.newBuilder()
                .uri(baseUri.resolve("/.well-known/oauth-protected-resource"))
                .GET()
                .build();
        HttpResponse<String> metadataResponse = http.send(metadataRequest, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, metadataResponse.statusCode());
        JsonObject metadata = new JsonObject(metadataResponse.body());
        assertTrue(metadata.getString("resource").endsWith("/mcp"));
        assertFalse(metadata.getJsonArray("authorization_servers").isEmpty());
        assertEquals("header", metadata.getJsonArray("bearer_methods_supported").getString(0));

        HttpRequest anonymous = HttpRequest.newBuilder()
                .uri(baseUri.resolve("/mcp"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"}"))
                .build();
        HttpResponse<String> response = http.send(anonymous, HttpResponse.BodyHandlers.ofString());
        assertEquals(401, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").contains("application/problem+json"));
        assertFalse(new JsonObject(response.body()).getString("errorId").isBlank());
        String challenge = response.headers().firstValue("WWW-Authenticate").orElse("");
        assertTrue(challenge.contains("resource_metadata="), challenge);
        assertTrue(challenge.contains("/.well-known/oauth-protected-resource"), challenge);

        HttpRequest wrongPrefix = HttpRequest.newBuilder()
                .uri(baseUri.resolve("/mcp"))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer not_ahem_key")
                .POST(HttpRequest.BodyPublishers.ofString("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"}"))
                .build();
        assertEquals(401, http.send(wrongPrefix, HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    void reportsTheLockDownStateWithoutOfferingToChangeIt() {
        wiremock.register(get(urlPathEqualTo("/api/v1/admin/lockdown"))
                .withHeader("Authorization", equalTo("Bearer " + TEST_KEY))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"active":true,"enteredAt":"2026-12-21T10:00:00Z","enteredBy":"admin"}
                                """)));

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsCall("get_lockdown_status", Map.of(), response -> {
                        assertFalse(response.isError());
                        assertTrue(new JsonObject(firstText(response)).getBoolean("active"));
                    })
                    .toolsList(page -> assertEquals(1, page.tools().stream()
                            .filter(tool -> tool.name().contains("lockdown"))
                            .count()))
                    .thenAssertResults();
        }
    }

    @Test
    void relaysAnUploadRequestAndDescribesThePutStep() {
        String sha256 = "a".repeat(64);
        String uploadUrl = "https://ahem.example.org/public/uploads/made-up.ticket";
        wiremock.register(post(urlPathEqualTo("/api/v1/media/upload-tickets"))
                .withHeader("Authorization", equalTo("Bearer " + TEST_KEY))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"alreadyStored\":false,\"asset\":null,\"uploadUrl\":\"" + uploadUrl
                                + "\",\"method\":\"PUT\",\"expiresAt\":\"2030-01-01T00:00:00Z\"}")));

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            assertTrue(client.initResult().instructions().contains("request_media_upload"));
            client.when()
                    .toolsCall("request_media_upload",
                            Map.of("filename", "teaser.mp4", "sizeBytes", 42, "sha256", sha256), response -> {
                                assertFalse(response.isError(), () -> firstText(response));
                                JsonObject ticket = new JsonObject(firstText(response));
                                assertEquals(uploadUrl, ticket.getString("uploadUrl"));
                                assertEquals("PUT", ticket.getString("method"));
                            })
                    .toolsList(page -> assertTrue(page.tools().stream()
                            .filter(tool -> "request_media_upload".equals(tool.name()))
                            .anyMatch(tool -> tool.description().contains("ONE HTTP PUT to uploadUrl"))))
                    .thenAssertResults();
        }

        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/media/upload-tickets"))
                .withRequestBody(equalToJson("{\"filename\":\"teaser.mp4\",\"sizeBytes\":42,\"sha256\":\""
                        + sha256 + "\"}")));
    }

    @Test
    void forwardsOAuthAccessTokenVerbatimToServer() {
        String oauthToken = "aht_oauth_access_token_01234567890123456789";
        wiremock.register(get(urlPathEqualTo("/api/v1/accounts/health"))
                .withHeader("Authorization", equalTo("Bearer " + oauthToken))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                [{"accountId":"%s","network":"X","handle":"@oauth","status":"ACTIVE","healthStatus":"HEALTHY"}]
                                """.formatted(ACCOUNT_ID))));

        try (McpStreamableTestClient client = clientWithKey(oauthToken)) {
            client.when()
                    .toolsCall("list_accounts", Map.of(), response -> {
                        assertFalse(response.isError());
                        JsonArray accounts = new JsonArray(firstText(response));
                        assertEquals("@oauth", accounts.getJsonObject(0).getString("handle"));
                    })
                    .thenAssertResults();
        }

        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/accounts/health"))
                .withHeader("Authorization", equalTo("Bearer " + oauthToken)));
    }

    @Test
    void publicationToolsReturnTheLinkToThePublishedPost() {
        String link = "https://x.com/ahem/status/1";
        String publication = """
                {"id":"%s","accountId":"11111111-1111-1111-1111-111111111111","network":"x","format":"X_THREAD","status":"PUBLISHED","externalId":"1","permalink":"%s","aiGenerated":false,"version":1,"items":[],"steps":[],"allowedActions":[]}
                """
                .formatted(PUB_ID, link);
        wiremock.register(get(urlPathEqualTo("/api/v1/publications/" + PUB_ID))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(publication)));
        wiremock.register(get(urlPathEqualTo("/api/v1/publications"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[" + publication + "],\"nextCursor\":null}")));

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsCall("get_publication", Map.of("id", PUB_ID.toString()), response -> {
                        assertFalse(response.isError(), () -> firstText(response));
                        assertEquals(link, new JsonObject(firstText(response)).getString("permalink"));
                    })
                    .toolsCall("list_publications", Map.of(), response -> {
                        assertFalse(response.isError(), () -> firstText(response));
                        assertEquals(link, new JsonObject(firstText(response)).getJsonArray("items")
                                .getJsonObject(0).getString("permalink"));
                    })
                    .thenAssertResults();
        }
    }

    @Test
    void theSeriesToolsSendTheQuietWeekdaysAndShowThem() {
        String series = """
                {"id":"%s","slug":"calm","title":"Calm","timezone":"UTC","quietWeekdays":["SUNDAY"]}
                """.formatted(ACCOUNT_ID);
        wiremock.register(post(urlPathEqualTo("/api/v1/series"))
                .withRequestBody(equalToJson(
                        "{\"slug\":\"calm\",\"title\":\"Calm\",\"quietWeekdays\":[\"SUNDAY\"]}", true, true))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json").withBody(series)));
        wiremock.register(patch(urlPathEqualTo("/api/v1/series/calm"))
                .withRequestBody(equalToJson("{\"quietWeekdays\":[]}"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody(series.replace("[\"SUNDAY\"]", "[]"))));

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsCall("create_series",
                            Map.of("slug", "calm", "title", "Calm", "quietWeekdays", List.of("SUNDAY")), response -> {
                                assertFalse(response.isError(), () -> firstText(response));
                                assertEquals(new JsonArray().add("SUNDAY"),
                                        new JsonObject(firstText(response)).getJsonArray("quietWeekdays"));
                            })
                    .toolsCall("update_series", Map.of("series", "calm", "quietWeekdays", List.of()), response -> {
                        assertFalse(response.isError(), () -> firstText(response));
                        assertEquals(new JsonArray(),
                                new JsonObject(firstText(response)).getJsonArray("quietWeekdays"));
                    })
                    .thenAssertResults();
        }
    }

    @Test
    void shiftKeepsNoApprovalWhileMcpApprovalIsOff() {
        wiremock.register(post(urlPathEqualTo("/api/v1/series/calm/shift"))
                .withRequestBody(equalToJson(
                        "{\"from\":\"2027-01-08\",\"byDays\":2,\"apply\":false,\"keepApproved\":false}", true, true))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""
                        {"applied":false,"blocked":false,"timezone":"UTC","confirmationHash":"abc","publications":[],
                         "skipped":[],"needsApproval":[],"findings":[]}
                        """)));

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsCall("shift_series",
                            Map.of("series", "calm", "from", "2027-01-08", "byDays", 2, "keepApproved", true),
                            response -> {
                                assertFalse(response.isError(), () -> firstText(response));
                                JsonObject result = new JsonObject(firstText(response));
                                assertEquals("abc", result.getJsonObject("shift").getString("confirmationHash"));
                                assertTrue(result.getString("approvalNote").contains("left SCHEDULED"));
                            })
                    .toolsCall("shift_series",
                            Map.of("series", "calm", "from", "2027-01-08", "byDays", 2, "apply", true),
                            response -> assertTrue(response.isError(), () -> firstText(response)))
                    .thenAssertResults();
        }
    }

    @Test
    void reviewReturnsFullTextAndTheSameHashAsTheSingleRead() {
        String text = "word ".repeat(200).trim();
        String publication = """
                {"id":"%s","accountId":"%s","network":"x","format":"X_THREAD","status":"SCHEDULED","aiGenerated":false,"version":3,"items":[{"id":"%s","position":0,"text":"%s","media":[]}],"steps":[],"allowedActions":[]}
                """
                .formatted(PUB_ID, ACCOUNT_ID, PUB_ID, text);
        wiremock.register(get(urlPathEqualTo("/api/v1/publications/" + PUB_ID))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody(publication)));
        wiremock.register(get(urlPathEqualTo("/api/v1/publications"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"items\":[" + publication + "],\"nextCursor\":\"next\"}")));
        List<String> hashes = new CopyOnWriteArrayList<>();

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsCall("get_publication", Map.of("id", PUB_ID.toString()), response -> {
                        assertFalse(response.isError(), () -> firstText(response));
                        hashes.add(new JsonObject(firstText(response)).getString("confirmationHash"));
                    })
                    .toolsCall("review_publications", Map.of(), response -> {
                        assertFalse(response.isError(), () -> firstText(response));
                        JsonObject page = new JsonObject(firstText(response));
                        assertEquals("next", page.getString("nextCursor"));
                        JsonObject item = page.getJsonArray("items").getJsonObject(0);
                        assertEquals(text, item.getJsonArray("items").getJsonObject(0).getString("text"));
                        hashes.add(item.getString("confirmationHash"));
                    })
                    .thenAssertResults();
        }

        assertEquals(2, hashes.size());
        assertEquals(hashes.getFirst(), hashes.getLast());
        wiremock.verifyThat(getRequestedFor(urlPathEqualTo("/api/v1/publications"))
                .withQueryParam("view", equalTo("review"))
                .withQueryParam("size", equalTo("20")));
    }

    @Test
    void hidesApprovalAndPublishToolsAndExposesCalendarResource() {
        stubRules("PT5M", 5);

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            assertNotNull(client.initResult().instructions());
            assertTrue(client.initResult().instructions().contains("approve"));

            client.when()
                    .toolsList(page -> {
                        Set<String> names = page.tools().stream()
                                .map(McpAssured.ToolInfo::name)
                                .collect(Collectors.toSet());
                        assertTrue(names.containsAll(Set.of(
                                "whoami",
                                "list_accounts",
                                "list_series",
                                "create_series",
                                "update_series",
                                "shift_series",
                                "get_calendar",
                                "validate_calendar",
                                "list_publications",
                                "get_publication",
                                "review_publications",
                                "get_metrics",
                                "list_manual_tasks",
                                "get_agenda",
                                "get_lockdown_status",
                                "scan_kit",
                                "import_kit",
                                "create_publication",
                                "update_publication",
                                "schedule_publication",
                                "apply_calendar",
                                "cancel_publication",
                                "unapprove_publication",
                                "preview_composition",
                                "compose_post")));
                        assertFalse(names.contains("approve_publication"));
                        assertFalse(names.contains("publish_now"));
                        assertFalse(names.contains("retry_publication"));
                    })
                    .resourcesRead("ahem://rules/calendar", resource -> {
                        TextResourceContents text = (TextResourceContents) resource.contents().getFirst();
                        JsonObject json = new JsonObject(text.text());
                        assertEquals("PT5M", json.getJsonObject("calendar").getString("minLeadTime"));
                    })
                    .thenAssertResults();
        }
    }

    @Test
    void itemsArgumentDescriptionNamesEveryMediaRole() throws IOException {
        Set<String> roles = serverMediaRoles();

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsList(page -> {
                        for (String toolName : List.of("create_publication", "update_publication")) {
                            String description = page.tools().stream()
                                    .filter(tool -> tool.name().equals(toolName))
                                    .findFirst()
                                    .orElseThrow()
                                    .inputSchema()
                                    .getJsonObject("properties")
                                    .getJsonObject("items")
                                    .getString("description", "");
                            for (String role : roles) {
                                assertTrue(description.contains(role),
                                        () -> toolName + " does not name " + role + ": " + description);
                            }
                        }
                    })
                    .thenAssertResults();
        }
    }

    private static Set<String> serverMediaRoles() throws IOException {
        String source = Files.readString(MEDIA_ROLE_SOURCE);
        Matcher body = Pattern.compile("enum MediaRole \\{([^};]*)").matcher(source);
        assertTrue(body.find(), source);
        Set<String> roles = Pattern.compile("[A-Z][A-Z_]*")
                .matcher(body.group(1))
                .results()
                .map(MatchResult::group)
                .collect(Collectors.toSet());
        assertFalse(roles.isEmpty(), source);
        return roles;
    }

    @Test
    void withApprovalOffSchedulePublicationLooksExactlyAsWithoutApproval() {
        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsList(page -> {
                        McpAssured.ToolInfo schedule = page.tools().stream()
                                .filter(tool -> tool.name().equals("schedule_publication"))
                                .findFirst()
                                .orElseThrow();
                        assertEquals(
                                "Schedule a publication using either an explicit ISO-8601 offset timestamp (scheduledAt) or a local date-time (localDateTime) with optional IANA timezone. Never approves, whatever the role of the key: publishing still requires human approval.",
                                schedule.description());
                        assertEquals(new JsonObject("""
                                {"type":"object","properties":{
                                "id":{"type":"string","description":"Publication UUID."},
                                "scheduledAt":{"type":"string","description":"Optional ISO-8601 timestamp with offset."},
                                "localDateTime":{"type":"string","description":"Optional local date-time (YYYY-MM-DDTHH:MM)."},
                                "zone":{"type":"string","description":"Optional IANA timezone for localDateTime."}},
                                "required":["id"]}
                                """), schedule.inputSchema());
                        assertFalse(schedule.annotations().orElseThrow().destructiveHint());
                    })
                    .thenAssertResults();
        }
    }

    @Test
    void withApprovalOffSchedulingWithApproveIsRefusedBeforeAnythingIsSent() {
        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsCall("schedule_publication", Map.of(
                            "id", PUB_ID.toString(),
                            "scheduledAt", "2030-12-25T15:00:00Z",
                            "approve", true,
                            "confirmationHash", "anything"), response -> {
                                assertTrue(response.isError());
                                assertTrue(firstText(response).contains("nothing was scheduled"), firstText(response));
                            })
                    .thenAssertResults();
        }

        wiremock.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void theCalendarRulesResourceShowsWhatTheServerAnswersAtThatMoment() {
        stubRules("PT5M", 5);

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .resourcesRead("ahem://rules/calendar", resource -> assertRules(resource, "PT5M", 5))
                    .thenAssertResults();

            wiremock.resetMappings();
            stubRules("PT42M", 7);

            client.when()
                    .resourcesRead("ahem://rules/calendar", resource -> assertRules(resource, "PT42M", 7))
                    .thenAssertResults();
        }
    }

    @Test
    void theCalendarRulesResourceReportsARefusalInsteadOfInventingRules() {
        wiremock.register(get(urlPathEqualTo("/api/v1/rules"))
                .willReturn(aResponse()
                        .withStatus(403)
                        .withHeader("Content-Type", "application/problem+json")
                        .withBody("""
                                {"type":"about:blank","title":"Forbidden","status":403,"instance":"/api/v1/rules"}
                                """)));

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .resourcesRead("ahem://rules/calendar")
                    .withErrorAssert(error -> assertEquals("HTTP 403: Forbidden [/api/v1/rules]", error.message()))
                    .send()
                    .thenAssertResults();
        }
    }

    private void stubRules(String minLeadTime, int xDailyCap) {
        wiremock.register(get(urlPathEqualTo("/api/v1/rules"))
                .withHeader("Authorization", equalTo("Bearer " + TEST_KEY))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"calendar":{"minLeadTime":"%s","maxPublicationsPerNetworkPerDay":1,\
                                "defaultSlots":[{"network":"X","localTime":"10:00"}],\
                                "rules":[{"rule":"MIN_LEAD_TIME","severity":"ERROR"}]},\
                                "networks":[{"network":"X","dailyPublishingCapPerAccount":%d,"formats":[]},\
                                {"network":"LINKEDIN","dailyPublishingCapPerAccount":5,"formats":[\
                                {"format":"LINKEDIN_POST","singleItem":true,\
                                "media":{"maxAttachments":20,"maxSizeBytes":5000000,"maxImagePixels":36152319}}]}]}
                                """.formatted(minLeadTime, xDailyCap))));
    }

    private static void assertRules(ResourceResponse resource, String minLeadTime, int xDailyCap) {
        TextResourceContents text = (TextResourceContents) resource.contents().getFirst();
        JsonObject json = new JsonObject(text.text());
        assertEquals(minLeadTime, json.getJsonObject("calendar").getString("minLeadTime"));
        assertEquals(xDailyCap, json.getJsonArray("networks").getJsonObject(0)
                .getInteger("dailyPublishingCapPerAccount"));
        assertEquals(36_152_319, json.getJsonArray("networks").getJsonObject(1).getJsonArray("formats")
                .getJsonObject(0).getJsonObject("media").getInteger("maxImagePixels"));
    }

    @Test
    void forwardsBearerHeaderAndHandlesValidationAndForbiddenErrors() {
        wiremock.register(get(urlPathEqualTo("/api/v1/accounts/health"))
                .withHeader("Authorization", equalTo("Bearer " + TEST_KEY))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                [{"accountId":"%s","network":"X","handle":"@tester","status":"ACTIVE","healthStatus":"HEALTHY"}]
                                """.formatted(ACCOUNT_ID))));

        wiremock.register(get(urlPathEqualTo("/api/v1/series/demo-series/metrics"))
                .withHeader("Authorization", equalTo("Bearer " + TEST_KEY))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                                """
                                        {"series":"demo-series","timezone":"UTC","checkpointHours":48,"derivedMetricsDisclosure":"Ahem-computed","rows":[{"publicationId":"%s","impressions":1000,"saves":20,"savesPer1000":20.00}]}
                                        """
                                        .formatted(PUB_ID))));

        wiremock.register(get(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/metrics"))
                .withHeader("Authorization", equalTo("Bearer " + TEST_KEY))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                [{"publicationId":"%s","hoursAfterPublish":48,"impressions":1000,"saves":20,"source":"API"}]
                                """.formatted(PUB_ID))));

        wiremock.register(get(urlPathEqualTo("/api/v1/tasks"))
                .withHeader("Authorization", equalTo("Bearer " + TEST_KEY))
                .withQueryParam("status", equalTo("OPEN"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                [{"publicationId":"%s","kind":"NEEDS_ATTENTION","title":"Needs attention","status":"OPEN"}]
                                """.formatted(PUB_ID))));

        wiremock.register(get(urlPathEqualTo("/api/v1/series/demo-series/agenda"))
                .withHeader("Authorization", equalTo("Bearer " + TEST_KEY))
                .withQueryParam("lang", equalTo("pt"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                                """
                                        {"seriesSlug":"demo-series","seriesTitle":"Demo","timezone":"America/Sao_Paulo","language":"pt","days":[]}
                                        """)));

        wiremock.register(post(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/cancel"))
                .withHeader("Authorization", equalTo("Bearer " + TEST_KEY))
                .willReturn(aResponse()
                        .withStatus(403)
                        .withHeader("Content-Type", "application/problem+json")
                        .withBody(
                                """
                                        {"type":"about:blank","title":"Forbidden","status":403,"detail":"Role editor required","instance":"/api/v1/publications/%s/cancel"}
                                        """
                                        .formatted(PUB_ID))));

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsCall("list_accounts", Map.of(), response -> {
                        assertFalse(response.isError());
                        JsonArray accounts = new JsonArray(firstText(response));
                        assertEquals(1, accounts.size());
                        assertEquals("@tester", accounts.getJsonObject(0).getString("handle"));
                    })
                    .toolsCall("cancel_publication", Map.of("id", PUB_ID.toString()), response -> {
                        assertTrue(response.isError());
                        String msg = firstText(response);
                        assertTrue(msg.contains("403"), msg);
                        assertTrue(msg.contains("Forbidden"), msg);
                        assertTrue(msg.contains("Role editor required"), msg);
                        assertTrue(msg.contains("/api/v1/publications/" + PUB_ID + "/cancel"), msg);
                        assertFalse(msg.contains("Exception"), msg);
                    })
                    .toolsCall("create_publication", Map.of(
                            "accountId", ACCOUNT_ID.toString(),
                            "format", "X_THREAD",
                            "items", List.of()), response -> {
                                assertTrue(response.isError());
                                assertTrue(firstText(response).contains("items must not be empty"));
                            })
                    .toolsCall("get_publication", Map.of("id", "not-a-uuid"), response -> {
                        assertTrue(response.isError());
                        assertTrue(firstText(response).contains("valid UUID"));
                    })
                    .toolsCall("get_metrics", Map.of("series", "demo-series"), response -> {
                        assertFalse(response.isError());
                        JsonObject metrics = new JsonObject(firstText(response));
                        assertEquals("demo-series", metrics.getString("series"));
                        assertEquals(1, metrics.getJsonArray("rows").size());
                    })
                    .toolsCall("get_metrics", Map.of("publicationId", PUB_ID.toString()), response -> {
                        assertFalse(response.isError());
                        JsonArray snapshots = new JsonArray(firstText(response));
                        assertEquals(1, snapshots.size());
                        assertEquals("API", snapshots.getJsonObject(0).getString("source"));
                    })
                    .toolsCall("get_metrics", Map.of(), response -> {
                        assertTrue(response.isError());
                        assertTrue(firstText(response).contains("exactly one"));
                    })
                    .toolsCall("list_manual_tasks", Map.of("status", "OPEN"), response -> {
                        assertFalse(response.isError());
                        JsonArray tasks = new JsonArray(firstText(response));
                        assertEquals(1, tasks.size());
                        assertEquals("NEEDS_ATTENTION", tasks.getJsonObject(0).getString("kind"));
                    })
                    .toolsCall("get_agenda", Map.of("series", "demo-series", "lang", "pt"), response -> {
                        assertFalse(response.isError());
                        JsonObject agenda = new JsonObject(firstText(response));
                        assertEquals("demo-series", agenda.getString("seriesSlug"));
                        assertEquals("pt", agenda.getString("language"));
                    })
                    .thenAssertResults();
        }

        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/api/v1/accounts/health"))
                .withHeader("Authorization", equalTo("Bearer " + TEST_KEY)));
    }

    private McpStreamableTestClient clientWithKey(String key) {
        return McpAssured.newStreamableClient()
                .setBaseUri(baseUri)
                .setMcpPath("/mcp")
                .setBearerToken(key)
                .build()
                .connect();
    }

    private static String firstText(ToolResponse response) {
        return ((TextContent) response.firstContent()).text();
    }

    @Test
    @DisabledOnIntegrationTest("reads the server log")
    void refusalIsLoggedAsAnEventUnderTheErrorIdOfTheAnswer() throws Exception {
        List<Map<String, String>> events = new CopyOnWriteArrayList<>();
        ExtHandler collector = new ExtHandler() {
            @Override
            protected void doPublish(ExtLogRecord line) {
                events.add(line.getMdcCopy());
            }
        };
        Logger category = Logger.getLogger("dev.omatheusmesmo.ahem.problem");
        category.addHandler(collector);
        try {
            HttpResponse<String> refused = HttpClient.newHttpClient().send(HttpRequest.newBuilder()
                    .uri(baseUri.resolve("/mcp?token=not-for-the-log"))
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build(), HttpResponse.BodyHandlers.ofString());

            assertEquals(1, events.size());
            assertEquals(new JsonObject(refused.body()).getString("errorId"), events.getFirst().get("requestId"));
            assertEquals("request.problem", events.getFirst().get("event"));
            assertEquals("401", events.getFirst().get("status"));
            assertEquals("/mcp", events.getFirst().get("path"));
        } finally {
            category.removeHandler(collector);
        }
    }
}
