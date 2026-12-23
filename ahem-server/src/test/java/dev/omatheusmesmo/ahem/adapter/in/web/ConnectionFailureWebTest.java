package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
class ConnectionFailureWebTest {

    private static final String CALLBACK = "http://localhost:8080/oauth/callback/x";

    @Test
    void aDeniedConsentIsExplainedToTheBrowser() {
        returnFromX(startedState(), "access_denied")
                .statusCode(400)
                .contentType(containsString("text/html"))
                .body(containsString("X was not connected"))
                .body(containsString("declined"))
                .body(not(containsString("made-up-description")));
    }

    @Test
    void aRefusedCallbackAddressShowsTheExactAddressToRegister() {
        returnFromX(startedState(), "redirect_uri_mismatch")
                .statusCode(400)
                .body(containsString(">" + CALLBACK + "</code>"));
    }

    @Test
    void nothingOfTheRequestIsShownForAnUnknownAnswer() {
        returnFromX(startedState(), "<b>made-up-error</b>")
                .statusCode(400)
                .body(containsString("The connection did not finish."))
                .body(not(containsString("made-up")));
        returnFromX("unknown-" + UUID.randomUUID(), "access_denied")
                .statusCode(400)
                .body(containsString("The connection did not finish."));
    }

    @Test
    void aClientThatIsNotABrowserKeepsTheProblemDocument() {
        given().queryParam("state", startedState()).queryParam("error", "access_denied")
                .when().get("/oauth/callback/x")
                .then().statusCode(400).contentType("application/problem+json");
    }

    private static ValidatableResponse returnFromX(String state, String error) {
        return given().accept("text/html,application/xhtml+xml")
                .queryParam("state", state)
                .queryParam("error", error)
                .queryParam("error_description", "made-up-description")
                .when().get("/oauth/callback/x")
                .then();
    }

    private static String startedState() {
        String url = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/x")
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        return Arrays.stream(URI.create(url).getRawQuery().split("&"))
                .filter(pair -> pair.startsWith("state="))
                .map(pair -> URLDecoder.decode(pair.substring("state=".length()), StandardCharsets.UTF_8))
                .findFirst()
                .orElseThrow();
    }
}
