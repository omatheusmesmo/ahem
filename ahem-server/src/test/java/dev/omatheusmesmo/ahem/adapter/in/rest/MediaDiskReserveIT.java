package dev.omatheusmesmo.ahem.adapter.in.rest;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.greaterThan;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URL;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MediaFixtures;
import dev.omatheusmesmo.ahem.support.MultipartBodies;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.RestAssured;

@QuarkusIntegrationTest
@TestProfile(MediaDiskReserveIT.HugeReserveProfile.class)
class MediaDiskReserveIT {

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    @Test
    void thePackagedApplicationRefusesUploadsOfEitherKindAndStaysReady() throws Exception {
        String key = ApiKeys.secretWith("editor");
        byte[] png = MediaFixtures.png(64, 64, UUID.randomUUID().toString().getBytes());

        ApiKeys.withKey(key)
                .multiPart("file", "img.png", png, "image/png")
                .when().post("/api/v1/media")
                .then()
                .statusCode(507)
                .contentType("application/problem+json")
                .body("title", equalTo("Insufficient Storage"));

        HttpResponse<String> chunked = MultipartBodies.uploadChunked(RestAssured.port, key, png);
        assertEquals(507, chunked.statusCode(), chunked.body());

        ApiKeys.asAdmin()
                .when().get("/api/v1/admin/storage")
                .then()
                .statusCode(200)
                .body("reserveBytes", equalTo(1_099_511_627_776_000L))
                .body("totalBytes", greaterThan(0L));

        RestAssured.given().when().get(readiness).then().statusCode(200);
    }

    public static final class HugeReserveProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("it.min-free-space", "1000T");
        }
    }
}
