package dev.omatheusmesmo.ahem.adapter.in.security;

import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.forwardedFor;
import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.uniqueIpv4;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(RateLimitInstanceUnauthorizedTestProfile.class)
class RateLimitInstanceUnauthorizedTest {

    private static final int TOO_MANY_REQUESTS = 429;

    @Test
    void anExhaustedInstanceBudgetStillServesValidKeysAndStillRefusesInvalidOnes() {
        for (int attempt = 1; attempt <= 3; attempt++) {
            assertEquals(401, request(uniqueIpv4(), "ahm_wrong-key-" + attempt).statusCode());
        }

        Response refused = request(uniqueIpv4(), "ahm_wrong-key-after");
        assertEquals(TOO_MANY_REQUESTS, refused.statusCode());
        assertNotNull(refused.header("Retry-After"));
        assertEquals(200, request(uniqueIpv4(), SecurityTestResource.ADMIN_KEY).statusCode());

        String guesser = uniqueIpv4();
        for (int attempt = 1; attempt <= 10; attempt++) {
            assertEquals(TOO_MANY_REQUESTS, request(guesser, "ahm_guess-" + attempt).statusCode());
        }
        assertEquals(TOO_MANY_REQUESTS, request(guesser, SecurityTestResource.ADMIN_KEY).statusCode());
    }

    private static Response request(String address, String key) {
        return given()
                .header("X-Forwarded-For", forwardedFor(address))
                .header("Authorization", "Bearer " + key)
                .when().get("/api/v1/info")
                .then().extract().response();
    }
}
