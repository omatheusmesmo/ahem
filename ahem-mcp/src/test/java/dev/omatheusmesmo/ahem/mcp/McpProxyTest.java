package dev.omatheusmesmo.ahem.mcp;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;
import java.util.Map;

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

/** The proxy settings come from the environment that the Surefire configuration of this module sets. */
@QuarkusTest
@ConnectWireMock(restClient = "ahem-api")
class McpProxyTest {

    private static final String KEY = "ahm_mcp_proxy_test_key";
    private static final String CLIENT_ID = "mcp-proxy-client-id";
    private static final String CLIENT_SECRET = "mcp-proxy-client-secret";
    private static final String TOKEN = "mcp-proxy-token";

    @TestHTTPResource("/")
    URI baseUri;

    WireMock wiremock;

    @BeforeEach
    void reset() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        for (String path : List.of("/api/v1/series", "/api/v1/tasks")) {
            wiremock.register(get(urlPathEqualTo(path)).atPriority(9)
                    .willReturn(aResponse().withStatus(302)
                            .withHeader("Location", "https://team.example.com/login?meta=sign-in-jwt")));
        }
    }

    @Test
    void sendsTheStaticHeadersAndTheTokenOfTheCommand() {
        wiremock.register(get(urlPathEqualTo("/api/v1/series")).atPriority(1)
                .withHeader("Authorization", equalTo("Bearer " + KEY))
                .withHeader("CF-Access-Client-Id", equalTo(CLIENT_ID))
                .withHeader("CF-Access-Client-Secret", equalTo(CLIENT_SECRET))
                .withHeader("cf-access-token", equalTo(TOKEN))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("[]")));

        try (McpStreamableTestClient client = client()) {
            client.when()
                    .toolsCall("list_series", Map.of(), response -> assertFalse(response.isError(), text(response)))
                    .thenAssertResults();
        }
    }

    @Test
    void aRefusedRequestIsRetriedOnceAndThenExplainedWithoutSecrets() {
        try (McpStreamableTestClient client = client()) {
            client.when()
                    .toolsCall("list_manual_tasks", Map.of(), response -> {
                        String message = text(response);
                        assertTrue(response.isError());
                        assertTrue(message.contains("sign-in page at https://team.example.com"), message);
                        assertTrue(message.contains("proxy headers"), message);
                        for (String secret : List.of(CLIENT_ID, CLIENT_SECRET, TOKEN, KEY, "sign-in-jwt")) {
                            assertFalse(message.contains(secret), message);
                        }
                    })
                    .thenAssertResults();
        }

        wiremock.verifyThat(2, getRequestedFor(urlPathEqualTo("/api/v1/tasks")));
    }

    private McpStreamableTestClient client() {
        return McpAssured.newStreamableClient()
                .setBaseUri(baseUri)
                .setMcpPath("/mcp")
                .setBearerToken(KEY)
                .build()
                .connect();
    }

    private static String text(ToolResponse response) {
        return ((TextContent) response.firstContent()).text();
    }
}
