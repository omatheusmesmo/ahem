package dev.omatheusmesmo.ahem.mcp;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.jboss.logmanager.ExtLogRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import io.quarkiverse.mcp.server.test.McpAssured;
import io.quarkiverse.mcp.server.test.McpAssured.McpStreamableTestClient;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@ConnectWireMock(restClient = "ahem-api")
class McpServerCallLogTest {

    private static final String KEY = "ahm_mcp_call_log_key";
    private static final String PATH = "/api/v1/series";

    @TestHTTPResource("/")
    URI baseUri;

    WireMock wiremock;

    private final List<Map<String, String>> lines = new CopyOnWriteArrayList<>();
    private final List<String> levels = new CopyOnWriteArrayList<>();

    private final Handler handler = new Handler() {

        @Override
        public void publish(LogRecord record) {
            if (record instanceof ExtLogRecord extended) {
                lines.add(extended.getMdcCopy());
                levels.add(record.getLevel().getName());
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    };

    @BeforeEach
    void listen() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        Logger.getLogger(McpServerCallLogFilter.CATEGORY).addHandler(handler);
    }

    @AfterEach
    void stopListening() {
        Logger.getLogger(McpServerCallLogFilter.CATEGORY).removeHandler(handler);
    }

    @Test
    void aSuccessfulCallIsLoggedWithTheRequestIdOfTheServer() {
        answer(200, "0f8b6c1e-server-id");

        listSeries();

        assertEquals(1, lines.size());
        Map<String, String> line = lines.getFirst();
        assertEquals("outbound.completed", line.get("event"));
        assertEquals("GET", line.get("method"));
        assertEquals(PATH, line.get("path"));
        assertEquals("200", line.get("status"));
        assertEquals("0f8b6c1e-server-id", line.get("requestId"));
        assertEquals("INFO", levels.getFirst());
        assertFalse(line.toString().contains(KEY));
    }

    @Test
    void aRefusedCallIsAWarningAndAnUnexpectedIdIsLeftOut() {
        answer(403, "not an id \"with\" text");

        listSeries();

        assertEquals("403", lines.getFirst().get("status"));
        assertFalse(lines.getFirst().containsKey("requestId"));
        assertEquals("WARN", levels.getFirst());
    }

    private void answer(int status, String requestId) {
        wiremock.register(get(urlPathEqualTo(PATH)).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/json")
                .withHeader("X-Request-Id", requestId)
                .withBody("[]")));
    }

    private void listSeries() {
        try (McpStreamableTestClient client = McpAssured.newStreamableClient()
                .setBaseUri(baseUri)
                .setMcpPath("/mcp")
                .setBearerToken(KEY)
                .build()
                .connect()) {
            client.when()
                    .toolsCall("list_series", Map.of(), response -> {
                    })
                    .thenAssertResults();
        }
    }
}
