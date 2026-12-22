package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

import java.net.URL;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Verification is off by default, and then the header means nothing.
 */
@QuarkusTest
class ProxyAssertionDisabledTest {

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    @Test
    void noAssertionIsNeededAndAnInvalidOneIsIgnored() {
        given().when().get("/ui/login")
                .then()
                .statusCode(200)
                .body(containsString("j_security_check"));
        given().header("Cf-Access-Jwt-Assertion", "not-a-token")
                .header("Authorization", "Bearer " + SecurityTestResource.ADMIN_KEY)
                .when().get("/api/v1/info")
                .then()
                .statusCode(200);
        given().when().get(readiness)
                .then()
                .body("checks.find { it.name == 'Proxy assertion keys' }.status", equalTo("UP"))
                .body("checks.find { it.name == 'Proxy assertion keys' }.data.enabled", equalTo(false));
    }
}
