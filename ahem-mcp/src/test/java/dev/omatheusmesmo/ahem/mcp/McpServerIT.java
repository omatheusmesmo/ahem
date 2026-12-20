package dev.omatheusmesmo.ahem.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
class McpServerIT {

    @TestHTTPResource("/")
    URI baseUri;

    @Test
    void healthIsUpAndUnauthenticatedMcpIsRejected() throws Exception {
        HttpClient http = HttpClient.newHttpClient();

        HttpRequest ready = HttpRequest.newBuilder()
                .uri(baseUri.resolve("/q/health/ready"))
                .GET()
                .build();
        HttpResponse<String> readyResponse = http.send(ready, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, readyResponse.statusCode());
        assertTrue(readyResponse.body().contains("\"UP\""));

        HttpRequest mcp = HttpRequest.newBuilder()
                .uri(baseUri.resolve("/mcp"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"}"))
                .build();
        HttpResponse<String> mcpResponse = http.send(mcp, HttpResponse.BodyHandlers.ofString());
        assertEquals(401, mcpResponse.statusCode());
    }
}
