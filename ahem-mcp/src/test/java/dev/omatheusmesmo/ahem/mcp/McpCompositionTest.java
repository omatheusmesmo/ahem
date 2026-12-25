package dev.omatheusmesmo.ahem.mcp;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;

import io.quarkiverse.mcp.server.TextContent;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.vertx.core.json.JsonObject;

@QuarkusTest
@ConnectWireMock(restClient = "ahem-api")
class McpCompositionTest {

    private static final String TEST_KEY = "ahm_mcp_test_key";
    private static final String ACCOUNT_ID = "11111111-1111-1111-1111-111111111111";
    private static final String PUB_ID = "22222222-2222-2222-2222-222222222222";
    private static final String POST_ID = "33333333-3333-3333-3333-333333333333";
    private static final String COMPOSITION = "/api/v1/posts/" + POST_ID + "/composition";

    @TestHTTPResource("/")
    URI baseUri;

    WireMock wiremock;

    @BeforeEach
    void reset() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @Test
    void composePostWritesTheCompositionAndAppliesItWithoutSchedulingOrApproving() {
        wiremock.register(get(urlPathEqualTo("/api/v1/series/launch/posts"))
                .willReturn(jsonResponse(200, """
                        [{"id":"%s","seriesId":"%s","ordinal":1,"slug":"intro","title":"Intro"}]
                        """.formatted(POST_ID, POST_ID))));
        wiremock.register(put(urlPathEqualTo(COMPOSITION)).willReturn(jsonResponse(200, """
                {"postId":"%s","body":"Hi","aiGenerated":false,"media":[],"targets":[],"revision":0}
                """.formatted(POST_ID))));
        wiremock.register(post(urlPathEqualTo(COMPOSITION + "/apply")).willReturn(jsonResponse(200, """
                {"created":[{"accountId":"%s","publicationId":"%s"}],"updated":[],"skipped":[],"refused":[],
                "findings":[]}
                """.formatted(ACCOUNT_ID, PUB_ID))));

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsCall("compose_post", Map.of("post", "launch/intro", "composition", Map.of(
                            "body", "Hi",
                            "targets", List.of(Map.of(
                                    "accountId", ACCOUNT_ID,
                                    "scheduledAt", "2030-01-02T10:00:00Z",
                                    "override", Map.of("media", List.of()))))),
                            response -> {
                                assertFalse(response.isError(), firstText(response));
                                assertEquals(PUB_ID, new JsonObject(firstText(response))
                                        .getJsonArray("created").getJsonObject(0).getString("publicationId"));
                            })
                    .thenAssertResults();
        }

        wiremock.verifyThat(1, putRequestedFor(urlPathEqualTo(COMPOSITION))
                .withRequestBody(equalToJson("{\"targets\":[{\"override\":{\"media\":[]}}]}", false, true)));
        wiremock.verifyThat(1, postRequestedFor(urlPathEqualTo(COMPOSITION + "/apply")));
        wiremock.verifyThat(0, postRequestedFor(urlPathMatching("/api/v1/publications.*")));
    }

    @Test
    void bothToolsDescribeHowACompositionIsAdapted() {
        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsList(page -> {
                        for (String name : List.of("preview_composition", "compose_post")) {
                            String description = page.findByName(name).description();
                            assertTrue(description.contains("Without a format, the media choose it"), description);
                            assertTrue(description.contains("split at blank lines"), description);
                            assertTrue(description.contains("Only one account per network"), description);
                        }
                    })
                    .thenAssertResults();
        }
    }

    @Test
    void composePostReturnsTheFindingsThatRefusedIt() {
        wiremock.register(post(urlPathEqualTo(COMPOSITION + "/apply")).willReturn(aResponse()
                .withStatus(422)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("""
                        {"type":"about:blank","title":"Composition refused","status":422,"instance":"/x",
                        "refused":[{"accountId":"%s","reason":"error"}],
                        "findings":[{"severity":"ERROR","accountId":"%s","field":"text","limit":280,"found":300,
                        "excess":20,"message":"Too long: 300 of 280."}]}
                        """.formatted(ACCOUNT_ID, ACCOUNT_ID))));

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsCall("compose_post", Map.of("post", POST_ID), response -> {
                        assertTrue(response.isError());
                        JsonObject finding = new JsonObject(firstText(response)).getJsonArray("findings")
                                .getJsonObject(0);
                        assertEquals(280, finding.getInteger("limit"));
                        assertEquals(300, finding.getInteger("found"));
                        assertNotNull(response.structuredContent());
                    })
                    .thenAssertResults();
        }
    }

    @Test
    void previewCompositionLooksAtTheStoredCompositionAndWritesNothing() {
        wiremock.register(get(urlPathEqualTo(COMPOSITION)).willReturn(jsonResponse(200, """
                {"postId":"%s","body":"Stored","aiGenerated":false,"media":[],"targets":[],"revision":1}
                """.formatted(POST_ID))));
        wiremock.register(post(urlPathEqualTo(COMPOSITION + "/preview")).willReturn(jsonResponse(200, """
                {"publications":[],"findings":[]}
                """)));

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsCall("preview_composition", Map.of("post", POST_ID),
                            response -> assertFalse(response.isError(), firstText(response)))
                    .thenAssertResults();
        }

        wiremock.verifyThat(1, postRequestedFor(urlPathEqualTo(COMPOSITION + "/preview"))
                .withHeader("Accept", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.body", equalTo("Stored"))));
        wiremock.verifyThat(0, putRequestedFor(urlPathEqualTo(COMPOSITION)));
    }

    @Test
    void importKitReturnsTheCompositionFindingsThatRefusedIt() {
        wiremock.register(post(urlPathEqualTo("/api/v1/kits/import-path")).willReturn(aResponse()
                .withStatus(422)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("""
                        {"title":"Unprocessable Content","status":422,"refused":[],
                        "findings":[{"postKitFolder":"01-launch","severity":"ERROR","field":"text","limit":280,
                        "found":300,"excess":20,"message":"Too long: 300 of 280."}]}
                        """)));

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsCall("import_kit", Map.of("path", "demo"), response -> {
                        assertTrue(response.isError());
                        JsonObject finding = new JsonObject(firstText(response)).getJsonArray("findings")
                                .getJsonObject(0);
                        assertEquals("01-launch", finding.getString("postKitFolder"));
                        assertEquals(280, finding.getInteger("limit"));
                    })
                    .thenAssertResults();
        }
    }

    @Test
    void importKitSaysWhichKitFolderTheServerDidNotFind() {
        wiremock.register(post(urlPathEqualTo("/api/v1/kits/import-path")).willReturn(aResponse()
                .withStatus(404)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("""
                        {"title":"Resource not found","status":404,
                        "detail":"No kit folder under the kits root at demo"}
                        """)));

        try (McpStreamableTestClient client = clientWithKey(TEST_KEY)) {
            client.when()
                    .toolsCall("import_kit", Map.of("path", "demo"), response -> {
                        assertTrue(response.isError());
                        assertEquals("HTTP 404: Resource not found - No kit folder under the kits root at demo",
                                firstText(response));
                    })
                    .thenAssertResults();
        }
    }

    private static ResponseDefinitionBuilder jsonResponse(int status, String body) {
        return aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody(body);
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
}
