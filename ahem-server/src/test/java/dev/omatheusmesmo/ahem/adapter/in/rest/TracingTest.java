package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.CollectorStubResource.Collector;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TracingProfile;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

@QuarkusTest
@TestProfile(TracingProfile.class)
class TracingTest {

    private static final String PARENT_SPAN = "b7ad6b7169203331";

    Collector collector;

    @Test
    void theSpanOfAPublicMediaRequestDoesNotHoldItsToken() {
        String traceId = newTraceId();
        String token = "media-token-" + UUID.randomUUID();

        traced(traceId).when().get("/public/media/" + token + "/picture.jpg").then().extract();

        String exported = collector.await(traceId, "/public/media/{token}/{filename}");
        assertFalse(exported.contains(token));
    }

    @Test
    void theSpanOfAnOAuthCallbackDoesNotHoldItsQueryOrTheHeadersOfTheCaller() {
        String traceId = newTraceId();
        String code = "code-" + UUID.randomUUID();
        String state = "state-" + UUID.randomUUID();
        String baggage = "baggage-" + UUID.randomUUID();
        String vendorState = "vendor-" + UUID.randomUUID();

        traced(traceId)
                .header("baggage", "leak=" + baggage)
                .header("tracestate", "vendor=" + vendorState)
                .header("User-Agent", "agent-" + baggage)
                .queryParam("code", code)
                .queryParam("state", state)
                .when().get("/oauth/callback/x").then().extract();

        String exported = collector.await(traceId, "/oauth/callback/{network}");
        for (String secret : new String[] { code, state, baggage, vendorState }) {
            assertFalse(exported.contains(secret), secret);
        }
    }

    @Test
    void aWebhookGetsNoTraceHeadersAndItsAddressStaysOutOfTheSpans() throws InterruptedException {
        String traceId = newTraceId();
        int before = collector.webhooks().size();

        traced(traceId)
                .header("Authorization", "Bearer " + SecurityTestResource.ADMIN_KEY)
                .contentType("application/json")
                .body("{\"name\":\"traced-" + UUID.randomUUID() + "\",\"roles\":[\"reader\"]}")
                .when().post("/api/v1/api-keys").then().statusCode(201);

        awaitWebhookAfter(before);
        collector.await(traceId, "/api/v1/api-keys");
        Thread.sleep(Duration.ofSeconds(1));
        assertNull(collector.webhooks().getLast().getHeader("traceparent"));
        assertFalse(collector.exported().contains("very-secret-webhook-path"));
        assertFalse(collector.exported().contains(SecurityTestResource.ADMIN_KEY));
    }

    @Test
    void theLogLineCarriesTheTraceIdAndTheRequestIdStaysAsItWas() {
        String traceId = newTraceId();

        ExtractableResponse<Response> response = traced(traceId)
                .header("X-Request-Id", "chosen-by-the-client")
                .when().get("/api/v1/info").then().extract();

        String requestId = response.header("X-Request-Id");
        assertNotEquals("chosen-by-the-client", requestId);
        assertNotEquals(traceId, requestId);
        JsonPath line = TracingProfile.LOG.await("request.completed", "requestId", requestId);
        assertEquals(traceId, line.getString("mdc.traceId"));
    }

    private void awaitWebhookAfter(int count) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (collector.webhooks().size() <= count) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("No webhook was delivered");
            }
            Thread.sleep(50);
        }
    }

    private static RequestSpecification traced(String traceId) {
        return given().header("traceparent", "00-" + traceId + "-" + PARENT_SPAN + "-01");
    }

    private static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
