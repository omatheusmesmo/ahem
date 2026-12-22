package dev.omatheusmesmo.ahem.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.vertx.core.json.JsonObject;

@QuarkusIntegrationTest
class McpServerIT {

    private static final Pattern CONTENT_LENGTH = Pattern.compile("(?i)content-length: (\\d+)");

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

        HttpRequest metadata = HttpRequest.newBuilder()
                .uri(baseUri.resolve("/.well-known/oauth-protected-resource"))
                .GET()
                .build();
        HttpResponse<String> metadataResponse = http.send(metadata, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, metadataResponse.statusCode());
        assertTrue(metadataResponse.body().contains("authorization_servers"));

        HttpRequest mcp = HttpRequest.newBuilder()
                .uri(baseUri.resolve("/mcp"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"}"))
                .build();
        HttpResponse<String> mcpResponse = http.send(mcp, HttpResponse.BodyHandlers.ofString());
        assertEquals(401, mcpResponse.statusCode());
        assertTrue(mcpResponse.headers().firstValue("WWW-Authenticate").orElse("").contains("resource_metadata="));
    }

    @Test
    void rejectionCarriesAnEncodedQuoteBackslashAndControlCharacterAsValidJson() throws Exception {
        String path = "/mcp/a%22b%5Cc%01d";

        String response;
        try (Socket socket = send(path)) {
            response = readResponse(socket);
        }

        assertTrue(response.startsWith("HTTP/1.1 401"), response);
        String body = response.substring(response.indexOf('{'), response.lastIndexOf('}') + 1);
        assertEquals(path, new JsonObject(body).getString("instance"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "/mcp/a\"b", "/mcp/a\\b", "/mcp/a\u0001b" })
    void rawQuoteBackslashOrControlCharacterIsRefusedBeforeAnyBodyIsBuilt(String path) throws Exception {
        try (Socket socket = send(path)) {
            String statusLine = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)).readLine();

            assertTrue(statusLine.contains(" 400 "), statusLine);
        }
    }

    private static String readResponse(Socket socket) throws IOException {
        InputStream in = socket.getInputStream();
        StringBuilder head = new StringBuilder();
        while (!head.toString().endsWith("\r\n\r\n")) {
            int next = in.read();
            assertTrue(next >= 0, "the server closed the connection inside the headers: " + head);
            head.append((char) next);
        }
        Matcher length = CONTENT_LENGTH.matcher(head);
        assertTrue(length.find(), head.toString());
        return head + new String(in.readNBytes(Integer.parseInt(length.group(1))), StandardCharsets.UTF_8);
    }

    private Socket send(String path) throws Exception {
        String head = "GET " + path + " HTTP/1.1\r\nHost: " + baseUri.getAuthority() + "\r\nConnection: close\r\n\r\n";
        Socket socket = new Socket(baseUri.getHost(), baseUri.getPort());
        socket.setSoTimeout(10_000);
        socket.getOutputStream().write(head.getBytes(StandardCharsets.ISO_8859_1));
        socket.getOutputStream().flush();
        return socket;
    }
}
