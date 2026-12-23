package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(UntrustedProxyTestProfile.class)
class ForwardedHeadersUntrustedProxyTest {

    private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1");

    @Test
    void requestIdOfAClientThatIsNotATrustedProxyIsReplaced() {
        given()
                .header("X-Request-Id", "chosen-by-the-client")
                .header("X-Forwarded-Trusted-Proxy", "true")
                .when().get("/ui/login")
                .then().statusCode(200)
                .header("X-Request-Id", matchesPattern("[0-9a-f-]{36}"));
    }

    @Test
    void forwardedHeadersFromAPeerOutsideTheTrustedProxiesAreIgnored() {
        String username = "untrusted-" + UUID.randomUUID();

        ExtractableResponse<Response> login = given()
                .header("X-Forwarded-For", "198.51.100.210, 203.0.113.210")
                .header("X-Forwarded-Proto", "https")
                .formParam("j_username", username)
                .formParam("j_password", "not-the-password")
                .redirects().follow(false)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract();
        List<String> setCookies = login.headers().getValues("Set-Cookie");
        assertTrue(setCookies.stream().anyMatch(value -> value.startsWith("ahem-totp-challenge=")),
                "Expected the challenge cookie in " + setCookies);
        for (String cookie : setCookies) {
            assertFalse(cookie.contains("Secure"), "Untrusted peer, cookie must not be Secure: " + cookie);
        }

        for (int attempt = 1; attempt <= 3; attempt++) {
            given()
                    .header("X-Forwarded-For", "198.51.100." + (210 + attempt) + ", 203.0.113." + (210 + attempt))
                    .formParam("j_username", username)
                    .formParam("j_password", "not-the-password")
                    .redirects().follow(false)
                    .when().post("/ui/j_security_check")
                    .then().statusCode(attempt == 3 ? 429 : 302);
        }

        List<String> audited = auditAddressesFor(username);
        assertTrue(audited.size() >= 3, "Expected the failed logins in the audit log, got " + audited);
        assertTrue(audited.stream().allMatch(LOOPBACK::contains),
                "Audit must record the socket peer, never a forwarded value, got " + audited);
    }

    private static List<String> auditAddressesFor(String username) {
        return ApiKeys.asAdmin()
                .when().get("/api/v1/admin/audit?size=100")
                .then().statusCode(200)
                .extract().jsonPath().getList("$").stream()
                .map(event -> (Map<String, Object>) event)
                .filter(event -> username.equals(event.get("actor")))
                .map(event -> (String) event.get("clientAddress"))
                .toList();
    }
}
