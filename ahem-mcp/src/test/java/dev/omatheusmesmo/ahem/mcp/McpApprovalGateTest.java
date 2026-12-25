package dev.omatheusmesmo.ahem.mcp;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.api.YouTubeNotice;
import io.quarkiverse.mcp.server.TextContent;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.vertx.core.json.JsonObject;

@QuarkusTest
@TestProfile(McpApprovalGateTest.ApprovalEnabledProfile.class)
@ConnectWireMock(restClient = "ahem-api")
class McpApprovalGateTest {

    private static final String APPROVER_KEY = "ahm_approver_key";
    private static final UUID ACCOUNT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID PUB_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID ITEM_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final String EDITOR_KEY = "ahm_editor_key";
    private static final String SCHEDULE_PATH = "/api/v1/publications/" + PUB_ID + "/schedule";
    private static final String UNAPPROVE_PATH = "/api/v1/publications/" + PUB_ID + "/unapprove";

    @TestHTTPResource("/")
    URI baseUri;

    WireMock wiremock;

    @BeforeEach
    void reset() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @Test
    void twoStepApprovalRequiresMatchingConfirmationHashAndSurfacesYouTubeNotice() {
        wiremock.register(get(urlPathEqualTo("/api/v1/publications/" + PUB_ID))
                .withHeader("Authorization", equalTo("Bearer " + APPROVER_KEY))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(publicationJson("SCHEDULED"))));

        wiremock.register(post(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/approve"))
                .withHeader("Authorization", equalTo("Bearer " + APPROVER_KEY))
                .withQueryParam("version", equalTo("1"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(publicationJson("APPROVED"))));

        AtomicReference<String> hashRef = new AtomicReference<>();

        try (McpStreamableTestClient client = clientWithKey(APPROVER_KEY)) {
            client.when()
                    .toolsList(page -> {
                        Set<String> names = page.tools().stream()
                                .map(McpAssured.ToolInfo::name)
                                .collect(Collectors.toSet());
                        assertTrue(names.contains("approve_publication"));
                    })
                    .toolsCall("get_publication", Map.of("id", PUB_ID.toString()), response -> {
                        assertFalse(response.isError());
                        JsonObject json = new JsonObject(firstText(response));
                        assertNotNull(json.getString("confirmationHash"));
                        assertEquals(YouTubeNotice.UPLOAD,
                                json.getString("youtubeUploadNotice"));
                        assertEquals(ApprovalConfirmationHash.YOUTUBE_MADE_FOR_KIDS_NOTE,
                                json.getString("madeForKidsNote"));
                        hashRef.set(json.getString("confirmationHash"));
                    })
                    .toolsCall("approve_publication", Map.of(
                            "id", PUB_ID.toString(),
                            "confirmationHash", "0000stale"), response -> {
                                assertTrue(response.isError());
                                assertTrue(firstText(response).contains("stale"));
                            })
                    .thenAssertResults();

            wiremock.verify(0, postRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/approve")));

            client.when()
                    .toolsCall("approve_publication", Map.of(
                            "id", PUB_ID.toString(),
                            "confirmationHash", hashRef.get()), response -> {
                                assertFalse(response.isError(), firstText(response));
                                JsonObject json = new JsonObject(firstText(response));
                                assertEquals("APPROVED", json.getString("status"));
                            })
                    .thenAssertResults();
        }

        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/approve")));
    }

    @Test
    void schedulingWithoutApproveNeverApprovesWhateverTheKeyMayDo() {
        stubSchedule(APPROVER_KEY, "SCHEDULED");

        try (McpStreamableTestClient client = clientWithKey(APPROVER_KEY)) {
            client.when()
                    .toolsList(page -> {
                        McpAssured.ToolInfo schedule = page.tools().stream()
                                .filter(tool -> tool.name().equals("schedule_publication"))
                                .findFirst()
                                .orElseThrow();
                        assertTrue(schedule.description().contains("approve=true"), schedule.description());
                        JsonObject properties = schedule.inputSchema().getJsonObject("properties");
                        assertEquals("boolean", properties.getJsonObject("approve").getString("type"));
                        assertTrue(properties.containsKey("confirmationHash"));
                    })
                    .toolsCall("schedule_publication", Map.of(
                            "id", PUB_ID.toString(),
                            "scheduledAt", "2030-12-25T15:00:00Z"), response -> {
                                assertFalse(response.isError(), firstText(response));
                                assertEquals("SCHEDULED", new JsonObject(firstText(response)).getString("status"));
                            })
                    .thenAssertResults();
        }

        wiremock.verify(1, postRequestedFor(urlPathEqualTo(SCHEDULE_PATH)));
        wiremock.verify(0, postRequestedFor(urlPathEqualTo(SCHEDULE_PATH))
                .withRequestBody(matchingJsonPath("$[?(@.approve == true)]")));
    }

    @Test
    void schedulingWithApproveNeedsTheHashOfTheCurrentPreview() {
        stubGet(APPROVER_KEY, "SCHEDULED", 1);
        stubSchedule(APPROVER_KEY, "APPROVED");

        try (McpStreamableTestClient client = clientWithKey(APPROVER_KEY)) {
            AtomicReference<String> hashRef = new AtomicReference<>();
            client.when()
                    .toolsCall("get_publication", Map.of("id", PUB_ID.toString()), response -> hashRef
                            .set(new JsonObject(firstText(response)).getString("confirmationHash")))
                    .toolsCall("schedule_publication", approving(null), response -> {
                        assertTrue(response.isError());
                        assertTrue(firstText(response).contains("confirmationHash"), firstText(response));
                    })
                    .toolsCall("schedule_publication", approving("0000stale"), response -> {
                        assertTrue(response.isError());
                        assertTrue(firstText(response).contains("stale"), firstText(response));
                    })
                    .thenAssertResults();

            wiremock.resetMappings();
            stubGet(APPROVER_KEY, "SCHEDULED", 2);
            stubSchedule(APPROVER_KEY, "APPROVED");

            client.when()
                    .toolsCall("schedule_publication", approving(hashRef.get()), response -> {
                        assertTrue(response.isError());
                        assertTrue(firstText(response).contains("stale"), firstText(response));
                    })
                    .thenAssertResults();
        }

        wiremock.verify(0, postRequestedFor(urlPathEqualTo(SCHEDULE_PATH)));
    }

    @Test
    void anApproverSchedulesAndApprovesInOneRequest() {
        stubGet(APPROVER_KEY, "SCHEDULED", 1);
        stubSchedule(APPROVER_KEY, "APPROVED");

        try (McpStreamableTestClient client = clientWithKey(APPROVER_KEY)) {
            AtomicReference<String> hashRef = new AtomicReference<>();
            client.when()
                    .toolsCall("get_publication", Map.of("id", PUB_ID.toString()), response -> hashRef
                            .set(new JsonObject(firstText(response)).getString("confirmationHash")))
                    .thenAssertResults();

            client.when()
                    .toolsCall("schedule_publication", approving(hashRef.get()), response -> {
                        assertFalse(response.isError(), firstText(response));
                        assertEquals("APPROVED", new JsonObject(firstText(response)).getString("status"));
                    })
                    .thenAssertResults();
        }

        wiremock.verify(1, postRequestedFor(urlPathEqualTo(SCHEDULE_PATH))
                .withRequestBody(matchingJsonPath("$[?(@.approve == true)]"))
                .withRequestBody(matchingJsonPath("$[?(@.version == 1)]")));
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/approve")));
    }

    @Test
    void anEditorIsRefusedClearlyAfterOneRefusedRequest() {
        stubGet(EDITOR_KEY, "SCHEDULED", 1);
        wiremock.register(post(urlPathEqualTo(SCHEDULE_PATH))
                .willReturn(aResponse()
                        .withStatus(403)
                        .withHeader("Content-Type", "application/problem+json")
                        .withBody("""
                                {"type":"about:blank","title":"Forbidden","status":403,"instance":"%s"}
                                """.formatted(SCHEDULE_PATH))));

        try (McpStreamableTestClient client = clientWithKey(EDITOR_KEY)) {
            AtomicReference<String> hashRef = new AtomicReference<>();
            client.when()
                    .toolsCall("get_publication", Map.of("id", PUB_ID.toString()), response -> hashRef
                            .set(new JsonObject(firstText(response)).getString("confirmationHash")))
                    .thenAssertResults();

            client.when()
                    .toolsCall("schedule_publication", approving(hashRef.get()), response -> {
                        assertTrue(response.isError());
                        assertTrue(firstText(response).contains("approver role. Nothing was scheduled"),
                                firstText(response));
                    })
                    .thenAssertResults();
        }

        wiremock.verify(1, postRequestedFor(urlPathEqualTo(SCHEDULE_PATH))
                .withRequestBody(matchingJsonPath("$[?(@.approve == true)]")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(SCHEDULE_PATH)));
    }

    @Test
    void anApproverTakesAnApprovalBack() {
        stubMe(APPROVER_KEY, "\"reader\",\"editor\",\"approver\"");
        wiremock.register(post(urlPathEqualTo(UNAPPROVE_PATH))
                .withHeader("Authorization", equalTo("Bearer " + APPROVER_KEY))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(publicationJson("SCHEDULED"))));

        try (McpStreamableTestClient client = clientWithKey(APPROVER_KEY)) {
            client.when()
                    .toolsCall("unapprove_publication", Map.of("id", PUB_ID.toString()), response -> {
                        assertFalse(response.isError(), firstText(response));
                        assertEquals("SCHEDULED", new JsonObject(firstText(response)).getString("status"));
                    })
                    .thenAssertResults();
        }

        wiremock.verify(1, postRequestedFor(urlPathEqualTo(UNAPPROVE_PATH)));
    }

    @Test
    void anEditorCannotTakeAnApprovalBack() {
        stubMe(EDITOR_KEY, "\"reader\",\"editor\"");

        try (McpStreamableTestClient client = clientWithKey(EDITOR_KEY)) {
            client.when()
                    .toolsCall("unapprove_publication", Map.of("id", PUB_ID.toString()), response -> {
                        assertTrue(response.isError());
                        assertTrue(firstText(response).contains("approver role"), firstText(response));
                    })
                    .thenAssertResults();
        }

        wiremock.verify(0, postRequestedFor(urlPathEqualTo(UNAPPROVE_PATH)));
    }

    @Test
    void onlyAnApproverIsOfferedToUnapproveAnApprovedPublication() {
        stubAllowedActions(APPROVER_KEY, "\"unapprove\",\"publish_now\",\"cancel\"");
        stubAllowedActions(EDITOR_KEY, "\"unapprove\",\"cancel\"");

        assertEquals(List.of("unapprove", "cancel"), nextActions(APPROVER_KEY));
        assertEquals(List.of("cancel"), nextActions(EDITOR_KEY));
    }

    private List<Object> nextActions(String key) {
        AtomicReference<List<Object>> actions = new AtomicReference<>();
        try (McpStreamableTestClient client = clientWithKey(key)) {
            client.when()
                    .toolsCall("get_publication", Map.of("id", PUB_ID.toString()), response -> actions
                            .set(new JsonObject(firstText(response)).getJsonArray("allowedNextActions").stream()
                                    .toList()))
                    .thenAssertResults();
        }
        return actions.get();
    }

    @Test
    void anApproverKeepsApprovalsThroughASeriesShift() {
        stubMe(APPROVER_KEY, "\"reader\",\"editor\",\"approver\"");
        wiremock.register(post(urlPathEqualTo("/api/v1/series/calm/shift"))
                .withRequestBody(equalToJson("{\"keepApproved\":true}", true, true))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"applied":false,"blocked":false,"timezone":"UTC","confirmationHash":"abc",
                                 "publications":[{"id":"%s","accountId":"%s","network":"youtube",
                                   "status":"APPROVED","statusAfter":"APPROVED",
                                   "scheduledAt":"2027-01-08T12:00:00Z","newScheduledAt":"2027-01-09T12:00:00Z"}],
                                 "skipped":[],"needsApproval":[],"findings":[]}
                                """.formatted(PUB_ID, ACCOUNT_ID))));

        try (McpStreamableTestClient client = clientWithKey(APPROVER_KEY)) {
            client.when()
                    .toolsCall("shift_series",
                            Map.of("series", "calm", "from", "2027-01-08", "byDays", 1, "keepApproved", true),
                            response -> {
                                assertFalse(response.isError(), () -> firstText(response));
                                assertEquals(YouTubeNotice.UPLOAD,
                                        new JsonObject(firstText(response)).getString("youtubeUploadNotice"));
                            })
                    .thenAssertResults();
        }
    }

    @Test
    void anEditorCannotTakeApprovalsBackThroughASeriesShift() {
        stubMe(EDITOR_KEY, "\"reader\",\"editor\"");
        stubShiftPlan("calm", "\"%s\"".formatted(PUB_ID));
        stubShiftPlan("open", "");

        try (McpStreamableTestClient client = clientWithKey(EDITOR_KEY)) {
            client.when()
                    .toolsCall("shift_series", applying("calm"), response -> {
                        assertTrue(response.isError());
                        assertTrue(firstText(response).contains("approver role"), firstText(response));
                    })
                    .toolsCall("shift_series", applying("open"),
                            response -> assertFalse(response.isError(), () -> firstText(response)))
                    .thenAssertResults();
        }

        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/api/v1/series/calm/shift"))
                .withRequestBody(matchingJsonPath("$[?(@.apply == true)]")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/series/open/shift"))
                .withRequestBody(matchingJsonPath("$[?(@.apply == true)]")));
    }

    private void stubShiftPlan(String slug, String needsApproval) {
        wiremock.register(post(urlPathEqualTo("/api/v1/series/" + slug + "/shift"))
                .withHeader("Authorization", equalTo("Bearer " + EDITOR_KEY))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"applied":false,"blocked":false,"timezone":"UTC","confirmationHash":"abc",
                                 "publications":[],"skipped":[],"needsApproval":[%s],"findings":[]}
                                """.formatted(needsApproval))));
    }

    private static Map<String, Object> applying(String slug) {
        return Map.of("series", slug, "from", "2027-01-08", "byDays", 1, "apply", true, "confirmationHash", "abc");
    }

    private void stubAllowedActions(String key, String actions) {
        wiremock.register(get(urlPathEqualTo("/api/v1/publications/" + PUB_ID))
                .withHeader("Authorization", equalTo("Bearer " + key))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(publicationJson("APPROVED")
                                .replace("\"edit\",\"schedule\",\"cancel\",\"approve\"", actions))));
    }

    private void stubMe(String key, String roles) {
        wiremock.register(get(urlPathEqualTo("/api/v1/me"))
                .withHeader("Authorization", equalTo("Bearer " + key))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"%s","username":"someone","instanceRole":"USER","roleCeiling":"approver",\
                                "roles":[%s]}
                                """.formatted(ACCOUNT_ID, roles))));
    }

    private static Map<String, Object> approving(String confirmationHash) {
        Map<String, Object> args = new HashMap<>(Map.of(
                "id", PUB_ID.toString(),
                "scheduledAt", "2030-12-25T15:00:00Z",
                "approve", true));
        if (confirmationHash != null) {
            args.put("confirmationHash", confirmationHash);
        }
        return args;
    }

    private void stubGet(String key, String status, long version) {
        wiremock.register(get(urlPathEqualTo("/api/v1/publications/" + PUB_ID))
                .withHeader("Authorization", equalTo("Bearer " + key))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(publicationJson(status).replace("\"version\":1", "\"version\":" + version))));
    }

    private void stubSchedule(String key, String status) {
        wiremock.register(post(urlPathEqualTo(SCHEDULE_PATH))
                .withHeader("Authorization", equalTo("Bearer " + key))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(publicationJson(status))));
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

    private static String publicationJson(String status) {
        return """
                {
                  "id":"%s",
                  "accountId":"%s",
                  "network":"YOUTUBE",
                  "format":"YOUTUBE_SHORT",
                  "status":"%s",
                  "scheduledAt":"2026-12-25T15:00:00Z",
                  "aiGenerated":false,
                  "version":1,
                  "items":[{"id":"%s","position":0,"title":"Short","text":"Preview text","media":[]}],
                  "steps":[],
                  "allowedActions":["edit","schedule","cancel","approve"]
                }
                """.formatted(PUB_ID, ACCOUNT_ID, status, ITEM_ID);
    }

    public static class ApprovalEnabledProfile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("ahem.mcp.allow-approval", "true");
        }
    }
}
