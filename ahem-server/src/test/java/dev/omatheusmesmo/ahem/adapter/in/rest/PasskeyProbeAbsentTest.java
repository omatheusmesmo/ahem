package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class PasskeyProbeAbsentTest {

    @ParameterizedTest
    @ValueSource(strings = { "registration/options", "registration", "assertion/options", "assertion" })
    void theProbeIsNotPartOfTheDefaultBuild(String path) {
        ApiKeys.asAdmin().contentType("application/json").body("{}")
                .when().post("/api/v1/test/passkeys/" + path)
                .then().statusCode(404);
    }

    @ParameterizedTest
    @ValueSource(strings = { "/q/webauthn/register-options-challenge?username=admin",
            "/q/webauthn/login-options-challenge?username=admin", "/q/webauthn/webauthn.js", "/q/webauthn/logout",
            "/.well-known/webauthn" })
    void theRoutesOfTheExtensionAreRefused(String path) {
        given().redirects().follow(false).when().get(path).then().statusCode(401);
        ApiKeys.asAdmin().redirects().follow(false).when().get(path).then().statusCode(403);
    }

    @Test
    void theEndpointsOfTheExtensionAreOff() {
        ApiKeys.asAdmin().contentType("application/json").body("{}")
                .when().post("/q/webauthn/register")
                .then().statusCode(403);
        ApiKeys.asAdmin().contentType("application/json").body("{}")
                .when().post("/q/webauthn/login")
                .then().statusCode(403);
    }
}
