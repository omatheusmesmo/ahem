package dev.omatheusmesmo.ahem.mcp;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.Fault;

import io.quarkiverse.mcp.server.TextContent;
import io.quarkiverse.mcp.server.ToolResponse;
import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@ConnectWireMock(restClient = "ahem-api")
class McpErrorTextTest {

    private static final String KEY = "ahm_mcp_error_text_key";
    private static final String PATH = "/api/v1/series";

    @TestHTTPResource("/")
    URI baseUri;

    WireMock wiremock;

    @BeforeEach
    void reset() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @Test
    void aProblemNamesTheFieldOfEachViolation() {
        String message = errorFor(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/problem+json")
                .withBody("""
                        {"title":"Invalid request","detail":"A field breaks a rule","errorId":"abc123",
                         "violations":[{"field":"slug","in":"body","message":"is required"}]}
                        """));

        assertTrue(message.contains("Invalid request - A field breaks a rule"), message);
        assertTrue(message.contains("slug: is required"), message);
        assertTrue(message.contains("[errorId abc123]"), message);
    }

    @Test
    void aProxyPageIsNotPassedToTheAgent() {
        String message = errorFor(aResponse().withStatus(502)
                .withHeader("Content-Type", "text/html")
                .withBody("<html><body>upstream-secret-page</body></html>"));

        assertTrue(message.startsWith("HTTP 502"), message);
        assertTrue(message.contains("not an Ahem error document"), message);
        assertFalse(message.contains("upstream-secret-page"), message);
    }

    @Test
    void anEmptyBodyStillNamesTheStatus() {
        String message = errorFor(aResponse().withStatus(500));

        assertTrue(message.startsWith("HTTP 500"), message);
        assertTrue(message.contains("AHEM_MCP_SERVER_URL"), message);
    }

    @Test
    void jsonThatIsNotAProblemIsNotPassedToTheAgent() {
        String message = errorFor(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"error\":\"other-service\"}"));

        assertTrue(message.startsWith("HTTP 404"), message);
        assertTrue(message.contains("not an Ahem error document"), message);
        assertFalse(message.contains("other-service"), message);
    }

    @Test
    void aSuccessThatCannotBeReadIsNotCalledUnreachable() {
        String message = errorFor(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("not json"));

        assertTrue(message.contains("cannot be read"), message);
        assertFalse(message.contains("unreachable"), message);
    }

    @Test
    void aDroppedConnectionSaysWhichSettingToCheck() {
        String message = errorFor(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));

        assertTrue(message.contains("unreachable"), message);
        assertTrue(message.contains("AHEM_MCP_SERVER_URL"), message);
    }

    private String errorFor(ResponseDefinitionBuilder answer) {
        wiremock.register(get(urlPathEqualTo(PATH)).willReturn(answer));
        StringBuilder message = new StringBuilder();
        try (McpStreamableTestClient client = McpAssured.newStreamableClient()
                .setBaseUri(baseUri)
                .setMcpPath("/mcp")
                .setBearerToken(KEY)
                .build()
                .connect()) {
            client.when()
                    .toolsCall("list_series", Map.of(), response -> {
                        assertTrue(response.isError());
                        message.append(text(response));
                    })
                    .thenAssertResults();
        }
        return message.toString();
    }

    private static String text(ToolResponse response) {
        return ((TextContent) response.firstContent()).text();
    }
}
