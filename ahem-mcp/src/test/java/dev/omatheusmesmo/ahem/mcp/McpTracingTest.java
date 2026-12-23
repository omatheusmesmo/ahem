package dev.omatheusmesmo.ahem.mcp;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(McpTracingTest.Traced.class)
@ConnectWireMock(restClient = "ahem-api")
class McpTracingTest {

    private static final String TEST_KEY = "ahm_mcp_traced_key";
    private static final String LOCKDOWN = "/api/v1/admin/lockdown";
    private static final String TRACES = "/v1/traces";

    @TestHTTPResource("/")
    URI baseUri;

    WireMock wiremock;

    @Test
    void theTraceGoesOnToTheServerAndTheKeyStaysOutOfTheSpans() throws InterruptedException {
        wiremock.register(get(urlPathEqualTo(LOCKDOWN)).willReturn(aResponse()
                .withHeader("Content-Type", "application/json")
                .withBody("{\"active\":false}")));
        wiremock.register(post(urlPathEqualTo(TRACES)).willReturn(aResponse().withStatus(200)));

        try (McpStreamableTestClient client = McpAssured.newStreamableClient()
                .setBaseUri(baseUri)
                .setMcpPath("/mcp")
                .setBearerToken(TEST_KEY)
                .build()
                .connect()) {
            client.when()
                    .toolsCall("get_lockdown_status", Map.of(),
                            response -> assertFalse(response.isError()))
                    .thenAssertResults();
        }

        String traceparent = wiremock.find(getRequestedFor(urlPathEqualTo(LOCKDOWN))).getLast()
                .getHeader("traceparent");
        assertTrue(traceparent.matches("00-[0-9a-f]{32}-[0-9a-f]{16}-0[13]"), traceparent);
        String exported = awaitExportOf(traceparent.substring(3, 35));
        assertFalse(exported.contains(TEST_KEY));
    }

    private String awaitExportOf(String traceId) throws InterruptedException {
        String id = new String(HexFormat.of().parseHex(traceId), StandardCharsets.ISO_8859_1);
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (true) {
            String exported = wiremock.find(postRequestedFor(urlPathEqualTo(TRACES))).stream()
                    .map(request -> new String(request.getBody(), StandardCharsets.ISO_8859_1))
                    .collect(Collectors.joining());
            if (exported.contains(id)) {
                return exported;
            }
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Trace " + traceId + " was not exported");
            }
            Thread.sleep(50);
        }
    }

    public static class Traced implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "AHEM_TRACING_ENABLED", "true",
                    "AHEM_TRACING_ENDPOINT", "http://localhost:${quarkus.wiremock.devservices.port}",
                    "quarkus.otel.bsp.schedule.delay", "100ms");
        }
    }
}
