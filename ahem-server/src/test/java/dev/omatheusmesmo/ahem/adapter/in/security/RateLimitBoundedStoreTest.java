package dev.omatheusmesmo.ahem.adapter.in.security;

import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.callbackAttempt;
import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.loginAttempt;
import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.registration;
import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.uniqueIpv4;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(RateLimitBoundedStoreTestProfile.class)
class RateLimitBoundedStoreTest {

    private static final int TOO_MANY_REQUESTS = 429;

    @Test
    void instanceLoginLimitHoldsWhenEveryAttemptComesFromANewAddress() {
        int accepted = 0;
        int refused = 0;
        for (int attempt = 1; attempt <= 8; attempt++) {
            Response response = loginAttempt(uniqueIpv4());
            if (response.statusCode() == TOO_MANY_REQUESTS) {
                refused++;
                assertNotNull(response.header("Retry-After"));
            } else {
                assertEquals(302, response.statusCode());
                accepted++;
            }
        }
        assertEquals(5, accepted);
        assertEquals(3, refused);
    }

    @Test
    void instanceOAuthCallbackLimitHoldsWhenEveryRequestComesFromANewAddress() {
        int admitted = 0;
        int refused = 0;
        for (int request = 1; request <= 8; request++) {
            Response response = callbackAttempt(uniqueIpv4());
            if (response.statusCode() == TOO_MANY_REQUESTS) {
                refused++;
                assertNotNull(response.header("Retry-After"));
                assertTrue(response.jsonPath().getString("detail").contains("oauth-callback-instance"));
            } else {
                admitted++;
            }
        }
        assertEquals(5, admitted);
        assertEquals(3, refused);
    }

    @Test
    void dailyRegistrationCapHoldsAcrossAddresses() {
        for (int attempt = 1; attempt <= 3; attempt++) {
            assertEquals(201, registration(uniqueIpv4()).statusCode());
        }
        Response refused = registration(uniqueIpv4());
        assertEquals(TOO_MANY_REQUESTS, refused.statusCode());
        assertNotNull(refused.header("Retry-After"));
    }
}
