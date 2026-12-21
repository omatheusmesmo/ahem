package dev.omatheusmesmo.ahem.adapter.in.security;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(ProxyForwardingTestProfile.class)
class SecurityHeadersForwardedTest {

    @Test
    void hstsIsSentWhenTheResolvedSchemeIsHttps() {
        given()
                .header("X-Forwarded-For", "198.51.100.80, 203.0.113.80")
                .header("X-Forwarded-Proto", "https")
                .when().get("/.well-known/oauth-authorization-server")
                .then().statusCode(200)
                .header("Strict-Transport-Security", equalTo("max-age=31536000"));
    }

    @Test
    void hstsIsNotSentWhenTheResolvedSchemeIsHttp() {
        given()
                .header("X-Forwarded-For", "198.51.100.81, 203.0.113.81")
                .when().get("/.well-known/oauth-authorization-server")
                .then().statusCode(200)
                .header("Strict-Transport-Security", nullValue());
    }
}
