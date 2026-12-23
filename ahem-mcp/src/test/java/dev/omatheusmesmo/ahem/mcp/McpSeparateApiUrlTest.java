package dev.omatheusmesmo.ahem.mcp;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

/**
 * No REST client redirection here, and 127.0.0.1 tells these calls apart from a redirected client: the calls arrive only if the
 * configuration of the module sends them there.
 */
@QuarkusTest
@TestProfile(McpSeparateApiUrlTest.SeparateAddresses.class)
@ConnectWireMock
class McpSeparateApiUrlTest {

    @TestHTTPResource("/")
    URI baseUri;

    WireMock wiremock;

    @BeforeEach
    void reset() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @Test
    void theMetadataNamesThePublicAddressAndToolCallsReachTheServer() throws Exception {
        wiremock.register(get(urlPathEqualTo("/api/v1/series"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[]")));

        HttpResponse<String> metadata = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(baseUri.resolve("/.well-known/oauth-protected-resource")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        JsonArray servers = new JsonObject(metadata.body()).getJsonArray("authorization_servers");
        assertEquals(List.of("https://ahem.example.com"), servers.getList());
        try (McpStreamableTestClient client = McpAssured.newStreamableClient()
                .setBaseUri(baseUri)
                .setMcpPath("/mcp")
                .setBearerToken("ahm_mcp_addresses_test_key")
                .build()
                .connect()) {
            client.when()
                    .toolsCall("list_series", Map.of(), response -> assertFalse(response.isError()))
                    .thenAssertResults();
        }
        wiremock.verifyThat(1, getRequestedFor(urlPathEqualTo("/api/v1/series"))
                .withHeader("Host", equalTo(stubAuthority())));
    }

    private static String stubAuthority() {
        return "127.0.0.1:" + ConfigProvider.getConfig().getValue("quarkus.wiremock.devservices.port", String.class);
    }

    public static class SeparateAddresses implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("AHEM_MCP_SERVER_URL", "https://ahem.example.com",
                    "AHEM_MCP_API_URL", "http://127.0.0.1:${quarkus.wiremock.devservices.port}");
        }
    }
}
