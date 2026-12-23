package dev.omatheusmesmo.ahem.support;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * An OTLP collector that keeps what it receives, so that a test reads exactly what left the application, and the
 * address of a notify webhook whose path is its secret.
 */
public class CollectorStubResource implements QuarkusTestResourceLifecycleManager {

    public static final String WEBHOOK_PATH = "/hooks/T00000000/very-secret-webhook-path";

    private static final String TRACES_PATH = "/v1/traces";
    private static final Duration PATIENCE = Duration.ofSeconds(20);

    private WireMockServer server;

    @Override
    public Map<String, String> start() {
        server = new WireMockServer(wireMockConfig().dynamicPort());
        server.start();
        server.stubFor(post(urlEqualTo(TRACES_PATH)).willReturn(aResponse().withStatus(200)));
        server.stubFor(post(urlEqualTo(WEBHOOK_PATH)).willReturn(aResponse().withStatus(204)));
        String base = "http://127.0.0.1:" + server.port();
        return Map.of(
                "AHEM_TRACING_ENDPOINT", base,
                "quarkus.otel.bsp.schedule.delay", "100ms",
                "ahem.notify.webhook-url", base + WEBHOOK_PATH,
                "ahem.notify.webhook-secret", "test-webhook-signing-secret");
    }

    @Override
    public void stop() {
        if (server != null) {
            server.stop();
        }
    }

    @Override
    public void inject(TestInjector testInjector) {
        testInjector.injectIntoFields(new Collector(server),
                new TestInjector.MatchesType(Collector.class));
    }

    public static final class Collector {

        private final WireMockServer server;

        Collector(WireMockServer server) {
            this.server = server;
        }

        /**
         * Every export so far as one string of bytes. Names and attribute values are plain UTF-8 inside protobuf.
         */
        public String exported() {
            return received(TRACES_PATH).stream()
                    .map(request -> new String(request.getBody(), StandardCharsets.ISO_8859_1))
                    .collect(Collectors.joining());
        }

        public int exports() {
            return received(TRACES_PATH).size();
        }

        public List<LoggedRequest> webhooks() {
            return received(WEBHOOK_PATH);
        }

        /**
         * Waits until a span of the trace and every one of the texts was exported.
         */
        public String await(String traceId, String... texts) {
            String id = new String(HexFormat.of().parseHex(traceId), StandardCharsets.ISO_8859_1);
            long deadline = System.nanoTime() + PATIENCE.toNanos();
            while (true) {
                String exported = exported();
                if (exported.contains(id) && List.of(texts).stream().allMatch(exported::contains)) {
                    return exported;
                }
                if (System.nanoTime() > deadline) {
                    throw new AssertionError("Not exported: trace " + traceId + " with " + List.of(texts));
                }
                pause();
            }
        }

        private List<LoggedRequest> received(String path) {
            return server.findAll(postRequestedFor(urlEqualTo(path)));
        }

        private static void pause() {
            try {
                Thread.sleep(50);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        }
    }
}
