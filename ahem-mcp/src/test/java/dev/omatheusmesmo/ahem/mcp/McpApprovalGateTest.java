package dev.omatheusmesmo.ahem.mcp;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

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
                        assertEquals(ApprovalConfirmationHash.YOUTUBE_UPLOAD_NOTICE,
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
    void schedulingOverMcpNeverAsksForApprovalWhateverTheKeyMayDo() {
        wiremock.register(post(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/schedule"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(publicationJson("SCHEDULED"))));

        try (McpStreamableTestClient client = clientWithKey(APPROVER_KEY)) {
            client.when()
                    .toolsCall("schedule_publication", Map.of(
                            "id", PUB_ID.toString(),
                            "scheduledAt", "2030-12-25T15:00:00Z",
                            "approve", true), response -> {
                                assertFalse(response.isError(), firstText(response));
                                assertEquals("SCHEDULED", new JsonObject(firstText(response)).getString("status"));
                            })
                    .thenAssertResults();
        }

        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/schedule"))
                .withRequestBody(matchingJsonPath("$[?(@.approve == true)]")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/schedule")));
        wiremock.verify(0, postRequestedFor(urlPathEqualTo("/api/v1/publications/" + PUB_ID + "/approve")));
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
