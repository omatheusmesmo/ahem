package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import io.restassured.response.Response;

/**
 * Client identities for the rate-limit tests. The test profiles trust the loopback peer, so a test chooses
 * its client address with a forwarded header and keeps its buckets to itself.
 */
final class RateLimitClients {

    private static final String FORWARDED_FOR = "X-Forwarded-For";

    private RateLimitClients() {
    }

    static String uniqueIpv4() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return "10." + random.nextInt(256) + "." + random.nextInt(256) + "." + (1 + random.nextInt(254));
    }

    static String forwardedFor(String clientAddress) {
        return "198.51.100.7, " + clientAddress;
    }

    static Response loginAttempt(String clientAddress) {
        return given()
                .header(FORWARDED_FOR, forwardedFor(clientAddress))
                .formParam("j_username", "unknown-" + UUID.randomUUID())
                .formParam("j_password", "not-the-password")
                .redirects().follow(false)
                .when().post("/ui/j_security_check")
                .then().extract().response();
    }

    static Response callbackAttempt(String clientAddress) {
        return given()
                .header(FORWARDED_FOR, forwardedFor(clientAddress))
                .queryParam("code", "abc")
                .queryParam("state", "xyz")
                .when().get("/oauth/callback/linkedin")
                .then().extract().response();
    }

    static Response registration(String clientAddress) {
        return given()
                .header(FORWARDED_FOR, forwardedFor(clientAddress))
                .contentType("application/json")
                .body("{\"client_name\":\"rate-limit-" + UUID.randomUUID()
                        + "\",\"redirect_uris\":[\"http://127.0.0.1:9999/callback\"],"
                        + "\"token_endpoint_auth_method\":\"none\"}")
                .when().post("/oauth/register")
                .then().extract().response();
    }
}
