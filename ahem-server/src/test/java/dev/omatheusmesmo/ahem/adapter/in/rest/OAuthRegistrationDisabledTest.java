package dev.omatheusmesmo.ahem.adapter.in.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;

@QuarkusTest
@TestProfile(OAuthRegistrationDisabledTestProfile.class)
class OAuthRegistrationDisabledTest {

    @Test
    void registrationIsRejectedWithAnOAuthError() {
        given()
                .contentType(ContentType.JSON)
                .body("{\"client_name\":\"disabled-registration\",\"redirect_uris\":[\"https://client.example.com/callback\"],\"token_endpoint_auth_method\":\"none\"}")
                .when().post("/oauth/register")
                .then()
                .statusCode(403)
                .contentType("application/json")
                .body("error", equalTo("access_denied"))
                .body("error_description", containsString("registration is disabled"));
    }

    @Test
    void metadataOmitsRegistrationEndpointWhenRegistrationIsDisabled() {
        given()
                .when().get("/.well-known/oauth-authorization-server")
                .then()
                .statusCode(200)
                .body("issuer", notNullValue())
                .body("authorization_endpoint", containsString("/oauth/authorize"))
                .body(not(containsString("registration_endpoint")));
    }
}
