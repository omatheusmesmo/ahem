package dev.omatheusmesmo.ahem.adapter.in.security;

import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.forwardedFor;
import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.loginAttempt;
import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.registration;
import static dev.omatheusmesmo.ahem.adapter.in.security.RateLimitClients.uniqueIpv4;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.CapturedLog;
import dev.omatheusmesmo.ahem.support.DeviceSignIns;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.junit.DisabledOnIntegrationTest;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(RateLimitDefaultsTestProfile.class)
class RateLimitDefaultsTest {

    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final String PROBLEM_JSON = "application/problem+json";
    private static final int TOO_MANY_REQUESTS = 429;

    @Test
    void loginSubmissionsAreLimitedPerAddressWithRetryAfter() {
        String address = uniqueIpv4();
        for (int attempt = 1; attempt <= 5; attempt++) {
            assertEquals(302, loginAttempt(address).statusCode());
        }
        Response refused = loginAttempt(address);
        assertEquals(TOO_MANY_REQUESTS, refused.statusCode());
        assertNotNull(refused.header("Retry-After"));
        assertTrue(refused.contentType().startsWith("text/html"), refused.contentType());
        assertTrue(refused.body().asString().contains("Too many requests to the ui-login surface"));
        assertTrue(refused.body().asString().contains("Back to sign in"));
    }

    @Test
    void ipv6AddressesOfTheSameSlash64ShareOneLoginBucketAndOtherPrefixesDoNot() {
        for (int attempt = 1; attempt <= 5; attempt++) {
            assertEquals(302, loginAttempt("2001:db8:7a:1::10").statusCode());
        }
        assertEquals(TOO_MANY_REQUESTS, loginAttempt("2001:db8:7a:1:ffff::20").statusCode());
        assertEquals(302, loginAttempt("2001:db8:7a:2::10").statusCode());
    }

    @Test
    void anonymousLoginPagesAreLimitedPerAddress() {
        String address = uniqueIpv4();
        for (int attempt = 1; attempt <= 30; attempt++) {
            assertNotEquals(TOO_MANY_REQUESTS, anonymousLoginPage(address).statusCode());
        }
        assertEquals(TOO_MANY_REQUESTS, anonymousLoginPage(address).statusCode());
    }

    @Test
    void tokenEndpointIsLimitedWithAProblemDocument() {
        String address = uniqueIpv4();
        for (int attempt = 1; attempt <= 10; attempt++) {
            assertNotEquals(TOO_MANY_REQUESTS, tokenRequest(address).statusCode());
        }
        assertProblemRefusal(tokenRequest(address));
    }

    @Test
    void revocationEndpointIsLimitedWithAProblemDocument() {
        String address = uniqueIpv4();
        for (int attempt = 1; attempt <= 10; attempt++) {
            assertNotEquals(TOO_MANY_REQUESTS, revocationRequest(address).statusCode());
        }
        assertProblemRefusal(revocationRequest(address));
    }

    @Test
    void registrationIsLimitedPerAddressWithAProblemDocument() {
        String address = uniqueIpv4();
        for (int attempt = 1; attempt <= 3; attempt++) {
            assertEquals(201, registration(address).statusCode());
        }
        assertProblemRefusal(registration(address));
    }

    @Test
    void callbackRefusalIsTheProjectProblemDocumentNotTheBareExtensionResponse() {
        String address = uniqueIpv4();
        for (int attempt = 1; attempt <= 10; attempt++) {
            assertNotEquals(TOO_MANY_REQUESTS, callbackRequest(address).statusCode());
        }
        Response refused = callbackRequest(address);
        assertProblemRefusal(refused);
        assertEquals("Too Many Requests", refused.jsonPath().getString("title"));
        assertEquals(TOO_MANY_REQUESTS, refused.jsonPath().getInt("status"));
        assertTrue(refused.jsonPath().getString("detail").contains("oauth-callback"));
        assertTrue(refused.jsonPath().getString("instance").startsWith("/oauth/callback/"));
    }

    @Test
    void metadataIsLimitedPerAddress() {
        String address = uniqueIpv4();
        for (int attempt = 1; attempt <= 30; attempt++) {
            assertNotEquals(TOO_MANY_REQUESTS, metadataRequest(address).statusCode());
        }
        assertProblemRefusal(metadataRequest(address));
    }

    @Test
    @DisabledOnIntegrationTest("reads the server log")
    void theRefusalOfAnAnnotatedLimitIsInTheLogUnderItsErrorId() {
        String address = uniqueIpv4();
        for (int attempt = 1; attempt <= 30; attempt++) {
            metadataRequest(address);
        }
        CapturedLog log = CapturedLog.open();
        try {
            String errorId = metadataRequest(address).jsonPath().getString("errorId");

            assertEquals(1, log.events("request.problem", "requestId", errorId).size(), log.text());
        } finally {
            log.close();
        }
    }

    @Test
    void invalidPublicMediaTokensAreLimitedPerAddress() {
        String address = uniqueIpv4();
        for (int attempt = 1; attempt <= 20; attempt++) {
            assertNotEquals(TOO_MANY_REQUESTS, invalidMediaRequest(address).statusCode());
        }
        assertProblemRefusal(invalidMediaRequest(address));
    }

    @Test
    void invalidUploadTicketsAreLimitedPerAddress() {
        String address = uniqueIpv4();
        for (int attempt = 1; attempt <= 20; attempt++) {
            assertNotEquals(TOO_MANY_REQUESTS, invalidUploadRequest(address).statusCode());
        }
        Response refused = invalidUploadRequest(address);
        assertProblemRefusal(refused);
        assertEquals("/public/uploads/redacted", refused.jsonPath().getString("instance"));
    }

    @Test
    void unauthorizedApiRequestsStopBeforeTheCredentialIsCheckedEvenForAValidKey() {
        String address = uniqueIpv4();
        for (int attempt = 1; attempt <= 10; attempt++) {
            assertEquals(401, bearerRequest(address, "ahm_wrong-key-" + attempt).statusCode());
        }
        Response refused = bearerRequest(address, SecurityTestResource.ADMIN_KEY);
        assertProblemRefusal(refused);
    }

    @Test
    void authenticatedApiTrafficIsLimitedPerCredential() {
        String key = ApiKeys.secretWith("admin");
        int served = 0;
        boolean refused = false;
        String retryAfter = null;
        for (int attempt = 0; attempt < 400 && !refused; attempt++) {
            Response response = given()
                    .header("Authorization", "Bearer " + key)
                    .when().get("/api/v1/info")
                    .then().extract().response();
            if (response.statusCode() == TOO_MANY_REQUESTS) {
                refused = true;
                retryAfter = response.header("Retry-After");
            } else {
                assertEquals(200, response.statusCode());
                served++;
            }
        }
        assertTrue(refused, "The per-credential limit never refused a request");
        assertTrue(served >= 300, "Expected at least 300 requests before the limit, got " + served);
        assertNotNull(retryAfter);
    }

    @Test
    void repeatedRefusalsFromOneAddressAreAuditedOncePerWindow() {
        String address = uniqueIpv4();
        for (int attempt = 1; attempt <= 9; attempt++) {
            loginAttempt(address);
        }
        List<Map<String, Object>> events = ApiKeys.asAdmin()
                .when().get("/api/v1/admin/audit?size=100")
                .then().statusCode(200)
                .extract().jsonPath().getList("$");
        long refusals = events.stream()
                .filter(event -> "RATE_LIMITED".equals(event.get("action")))
                .filter(event -> address.equals(event.get("clientAddress")))
                .count();
        assertEquals(1, refusals);
    }

    @Test
    void deviceSignInRequestsAreLimitedPerAddress() {
        String address = RateLimitClients.uniqueIpv4();
        for (int request = 0; request < 5; request++) {
            assertEquals(400, deviceRequest(address).statusCode());
        }

        Response refused = deviceRequest(address);

        assertEquals(TOO_MANY_REQUESTS, refused.statusCode());
        assertNotNull(refused.header("Retry-After"));
    }

    @Test
    void guessingDeviceCodesIsLimitedPerUser() {
        String session = DeviceSignIns.adminSession(RateLimitClients.forwardedFor(RateLimitClients.uniqueIpv4()));
        for (int guess = 0; guess < 5; guess++) {
            DeviceSignIns.lookUp(session, "BCDF-GHJK").then().statusCode(400);
            DeviceSignIns.decide(session, "BCDF-GHJK", "approve", "reader").then().statusCode(400);
        }

        DeviceSignIns.lookUp(session, "BCDF-GHJK")
                .then()
                .statusCode(TOO_MANY_REQUESTS)
                .header("Retry-After", notNullValue());
    }

    private static Response deviceRequest(String address) {
        return given()
                .header(FORWARDED_FOR, forwardedFor(address))
                .formParam("client_id", "ahc_unknown")
                .when().post("/oauth/device_authorization")
                .then().extract().response();
    }

    private static Response anonymousLoginPage(String address) {
        return given()
                .header(FORWARDED_FOR, forwardedFor(address))
                .when().get("/ui/login")
                .then().extract().response();
    }

    private static Response tokenRequest(String address) {
        return given()
                .header(FORWARDED_FOR, forwardedFor(address))
                .formParam("grant_type", "refresh_token")
                .formParam("refresh_token", "not-a-real-token")
                .when().post("/oauth/token")
                .then().extract().response();
    }

    private static Response revocationRequest(String address) {
        return given()
                .header(FORWARDED_FOR, forwardedFor(address))
                .formParam("token", "not-a-real-token")
                .when().post("/oauth/revoke")
                .then().extract().response();
    }

    private static Response callbackRequest(String address) {
        return given()
                .header(FORWARDED_FOR, forwardedFor(address))
                .queryParam("code", "abc")
                .queryParam("state", "xyz")
                .when().get("/oauth/callback/linkedin")
                .then().extract().response();
    }

    private static Response metadataRequest(String address) {
        return given()
                .header(FORWARDED_FOR, forwardedFor(address))
                .when().get("/.well-known/oauth-authorization-server")
                .then().extract().response();
    }

    private static Response invalidMediaRequest(String address) {
        return given()
                .header(FORWARDED_FOR, forwardedFor(address))
                .when().get("/public/media/not-a-valid-token/file.jpg")
                .then().extract().response();
    }

    private static Response invalidUploadRequest(String address) {
        return given()
                .header(FORWARDED_FOR, forwardedFor(address))
                .when().put("/public/uploads/not-a-valid.ticket")
                .then().extract().response();
    }

    private static Response bearerRequest(String address, String key) {
        return given()
                .header(FORWARDED_FOR, forwardedFor(address))
                .header("Authorization", "Bearer " + key)
                .when().get("/api/v1/info")
                .then().extract().response();
    }

    private static void assertProblemRefusal(Response refused) {
        assertEquals(TOO_MANY_REQUESTS, refused.statusCode());
        assertTrue(refused.contentType().startsWith(PROBLEM_JSON), refused.contentType());
        assertNotNull(refused.header("Retry-After"));
        assertNotNull(refused.jsonPath().getString("detail"));
        assertNotNull(refused.jsonPath().getString("instance"));
        assertNotNull(refused.jsonPath().getString("errorId"));
        assertEquals(refused.header("X-Request-Id"), refused.jsonPath().getString("errorId"));
        assertEquals("about:blank", refused.jsonPath().getString("type"));
        assertEquals("Too Many Requests", refused.jsonPath().getString("title"));
        assertEquals(TOO_MANY_REQUESTS, refused.jsonPath().getInt("status"));
    }
}
