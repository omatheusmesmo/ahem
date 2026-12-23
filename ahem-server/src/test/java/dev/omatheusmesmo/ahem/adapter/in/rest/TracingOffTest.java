package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.CollectorStubResource.Collector;
import dev.omatheusmesmo.ahem.support.TracingOffProfile;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.path.json.JsonPath;

@QuarkusTest
@TestProfile(TracingOffProfile.class)
class TracingOffTest {

    Collector collector;

    @Test
    void byDefaultNothingIsSentAndTheLogHasNoTraceFields() throws InterruptedException {
        String requestId = given()
                .header("traceparent", "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01")
                .when().get("/oauth/callback/x")
                .then().extract().header("X-Request-Id");

        JsonPath line = TracingOffProfile.LOG.await("request.completed", "requestId", requestId);
        Thread.sleep(Duration.ofSeconds(2));
        assertNull(line.getString("mdc.traceId"));
        assertNull(line.getString("mdc.spanId"));
        assertEquals(0, collector.exports());
    }
}
