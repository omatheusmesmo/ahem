package dev.omatheusmesmo.ahem.mcp;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;
import java.util.Map;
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
import io.quarkus.test.junit.TestProfile;
import io.vertx.core.json.JsonObject;

/**
 * The MCP server holds no user state: every tool has to reach the Ahem server with the token of its caller and show
 * only what the server answered to that token. The server side of the isolation is tested in {@code ahem-server}.
 */
@QuarkusTest
@TestProfile(McpApprovalGateTest.ApprovalEnabledProfile.class)
@ConnectWireMock(restClient = "ahem-api")
class McpIsolationTest {

    private static final String KEY_A = "ahm_user_a";
    private static final String KEY_B = "ahm_user_b";
    private static final String ID = UUID.fromString("66666666-6666-6666-6666-666666666666").toString();
    private static final String SERIES = "shared-slug";

    private static final Map<String, Map<String, Object>> CALLS = Map.ofEntries(
            Map.entry("whoami", Map.of()),
            Map.entry("list_accounts", Map.of()),
            Map.entry("list_series", Map.of()),
            Map.entry("create_series", Map.of("slug", SERIES, "title", "made up")),
            Map.entry("shift_series", Map.of("series", SERIES, "from", "2027-01-05", "byDays", 1)),
            Map.entry("update_series", Map.of("series", SERIES, "quietWeekdays", List.of("SUNDAY"))),
            Map.entry("get_calendar", Map.of("series", SERIES)),
            Map.entry("validate_calendar", Map.of("series", SERIES)),
            Map.entry("list_publications", Map.of()),
            Map.entry("review_publications", Map.of()),
            Map.entry("get_publication", Map.of("id", ID)),
            Map.entry("get_metrics", Map.of("series", SERIES)),
            Map.entry("list_manual_tasks", Map.of()),
            Map.entry("get_agenda", Map.of("series", SERIES)),
            Map.entry("list_audit_events", Map.of()),
            Map.entry("get_lockdown_status", Map.of()),
            Map.entry("scan_kit", Map.of("path", "/nowhere")),
            Map.entry("import_kit", Map.of("path", SERIES)),
            Map.entry("request_media_upload",
                    Map.of("filename", "made-up.png", "sizeBytes", 10, "sha256", "a".repeat(64))),
            Map.entry("create_publication", Map.of("accountId", ID, "format", "X_THREAD",
                    "items", List.of(Map.of("position", 0, "text", "made up")))),
            Map.entry("update_publication", Map.of("id", ID, "expectedVersion", 1,
                    "items", List.of(Map.of("position", 0, "text", "made up")))),
            Map.entry("schedule_publication", Map.of("id", ID, "scheduledAt", "2027-01-05T10:00:00Z")),
            Map.entry("apply_calendar", Map.of("series", SERIES, "startDate", "2027-01-05")),
            Map.entry("cancel_publication", Map.of("id", ID)),
            Map.entry("unapprove_publication", Map.of("id", ID)),
            Map.entry("preview_composition", Map.of("post", ID)),
            Map.entry("compose_post", Map.of("post", ID)),
            Map.entry("approve_publication", Map.of("id", ID, "confirmationHash", "made-up")));

    @TestHTTPResource("/")
    URI baseUri;

    WireMock wiremock;

    @BeforeEach
    void reset() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @Test
    void everyToolActsWithTheTokenOfItsCallerAndShowsOnlyThatAnswer() {
        answerNotFound(KEY_A, "only-for-a");
        answerNotFound(KEY_B, "only-for-b");

        try (McpStreamableTestClient a = clientWithKey(KEY_A); McpStreamableTestClient b = clientWithKey(KEY_B)) {
            a.when().toolsList(page -> assertEquals(CALLS.keySet(),
                    page.tools().stream().map(McpAssured.ToolInfo::name).collect(Collectors.toSet()),
                    "add the new tool to this test")).thenAssertResults();
            CALLS.forEach((tool, arguments) -> {
                assertShowsOnly(b, tool, arguments, "only-for-b", "only-for-a");
                assertShowsOnly(a, tool, arguments, "only-for-a", "only-for-b");
            });
        }
    }

    @Test
    void whoamiAnswersEachCallerWithTheirOwnUser() {
        answerAs(KEY_A, "alice", "INSTANCE_ADMIN");
        answerAs(KEY_B, "bob", "USER");

        try (McpStreamableTestClient a = clientWithKey(KEY_A); McpStreamableTestClient b = clientWithKey(KEY_B)) {
            assertEquals("alice", new JsonObject(call(a, "whoami", Map.of())).getString("username"));
            assertEquals("bob", new JsonObject(call(b, "whoami", Map.of())).getString("username"));
        }
    }

    @Test
    void scanningTheHostIsForTheInstanceAdministrator() {
        answerAs(KEY_B, "bob", "USER");

        try (McpStreamableTestClient b = clientWithKey(KEY_B)) {
            assertTrue(call(b, "scan_kit", Map.of("path", "/nowhere")).contains("instance administrator"));
        }
    }

    @Test
    void scanningAFolderThatTheHostDoesNotHaveSaysWhereItLooked() {
        answerAs(KEY_A, "alice", "INSTANCE_ADMIN");

        try (McpStreamableTestClient a = clientWithKey(KEY_A)) {
            String answer = call(a, "scan_kit", Map.of("path", "/nowhere"));

            assertTrue(answer.contains("No kit folder at /nowhere on the host of the MCP server"), answer);
        }
    }

    private void answerNotFound(String key, String detail) {
        wiremock.register(any(anyUrl()).withHeader("Authorization", equalTo("Bearer " + key))
                .willReturn(aResponse().withStatus(404)
                        .withHeader("Content-Type", "application/problem+json")
                        .withBody("{\"title\":\"Not Found\",\"status\":404,\"detail\":\"" + detail + "\"}")));
    }

    private void answerAs(String key, String username, String instanceRole) {
        wiremock.register(get(urlPathEqualTo("/api/v1/me")).withHeader("Authorization", equalTo("Bearer " + key))
                .willReturn(aResponse().withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"" + ID + "\",\"username\":\"" + username + "\",\"instanceRole\":\""
                                + instanceRole + "\",\"roleCeiling\":\"editor\",\"roles\":[\"reader\"]}")));
    }

    private static void assertShowsOnly(McpStreamableTestClient client, String tool, Map<String, Object> arguments,
            String own, String other) {
        String text = call(client, tool, arguments);
        assertTrue(text.contains(own), () -> tool + ": " + text);
        assertFalse(text.contains(other), () -> tool + ": " + text);
    }

    private static String call(McpStreamableTestClient client, String tool, Map<String, Object> arguments) {
        AtomicReference<ToolResponse> result = new AtomicReference<>();
        client.when().toolsCall(tool, arguments, result::set).thenAssertResults();
        return ((TextContent) result.get().firstContent()).text();
    }

    private McpStreamableTestClient clientWithKey(String key) {
        return McpAssured.newStreamableClient()
                .setBaseUri(baseUri)
                .setMcpPath("/mcp")
                .setBearerToken(key)
                .build()
                .connect();
    }
}
