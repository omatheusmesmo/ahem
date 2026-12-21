package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(ProxyForwardingTestProfile.class)
class ForwardedHeadersForwardingTest {

    @Test
    void appendedAddressKeysTheLimiterAndReachesTheAuditLogWhileTheLeftmostValueIsIgnored() {
        String username = "forwarded-" + UUID.randomUUID();
        for (int attempt = 1; attempt <= 3; attempt++) {
            given()
                    .header("X-Forwarded-For", "198.51.100." + attempt + ", 203.0.113.40")
                    .formParam("j_username", username)
                    .formParam("j_password", "not-the-password")
                    .redirects().follow(false)
                    .when().post("/ui/j_security_check")
                    .then().statusCode(attempt == 3 ? 429 : 302);
        }

        List<String> audited = ApiKeys.asAdmin()
                .when().get("/api/v1/admin/audit?size=100")
                .then().statusCode(200)
                .extract().jsonPath().getList("$").stream()
                .map(event -> (Map<String, Object>) event)
                .filter(event -> username.equals(event.get("actor")))
                .map(event -> (String) event.get("clientAddress"))
                .toList();
        assertTrue(audited.size() >= 2, "Expected the two failed logins in the audit log, got " + audited);
        assertTrue(audited.stream().allMatch("203.0.113.40"::equals),
                "Audit must record the appended address and ignore the leftmost one, got " + audited);
    }

    @Test
    void cookiesAreSecureWhenTheResolvedSchemeIsHttps() {
        ExtractableResponse<Response> login = given()
                .header("X-Forwarded-For", "198.51.100.99, 203.0.113.41")
                .header("X-Forwarded-Proto", "https")
                .formParam("j_username", "secure-" + UUID.randomUUID())
                .formParam("j_password", "not-the-password")
                .redirects().follow(false)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract();

        List<String> setCookies = login.headers().getValues("Set-Cookie");
        assertTrue(setCookies.stream().anyMatch(value -> value.startsWith("ahem-totp-challenge=")),
                "Expected the challenge cookie in " + setCookies);
        setCookies.forEach(cookie -> assertTrue(cookie.contains("Secure"), "Cookie must be Secure: " + cookie));
    }

    @Test
    void registrationLimiterKeysOnTheAppendedAddressNotTheClientSuppliedValue() {
        for (int attempt = 1; attempt <= 3; attempt++) {
            given()
                    .header("X-Forwarded-For", "198.51.100." + (70 + attempt) + ", 203.0.113.61")
                    .contentType("application/json")
                    .body(registrationBody())
                    .when().post("/oauth/register")
                    .then().statusCode(attempt == 3 ? 429 : 201);
        }
    }

    @Test
    void registrationLimiterDoesNotThrottleDifferentAppendedAddressesTogether() {
        for (int attempt = 1; attempt <= 3; attempt++) {
            given()
                    .header("X-Forwarded-For", "198.51.100.90, 203.0.113." + (80 + attempt))
                    .contentType("application/json")
                    .body(registrationBody())
                    .when().post("/oauth/register")
                    .then().statusCode(201);
        }
    }

    private static String registrationBody() {
        return "{\"client_name\":\"forwarding-test-" + UUID.randomUUID()
                + "\",\"redirect_uris\":[\"http://127.0.0.1:9999/callback\"],"
                + "\"token_endpoint_auth_method\":\"none\"}";
    }
}
