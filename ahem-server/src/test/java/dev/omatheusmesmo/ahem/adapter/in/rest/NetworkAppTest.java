package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.support.TestUsers.withBearer;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class NetworkAppTest {

    private static final String PATH = "/api/v1/me/network-apps/x";

    @Test
    void eachUserKeepsTheirOwnDeveloperAppAndTheSecretNeverComesBack() {
        TestUser first = TestUsers.create("approver");
        TestUser second = TestUsers.create("approver");
        String firstToken = first.authorize("approver").accessToken();
        String secondToken = second.authorize("approver").accessToken();
        String clientId = "app-" + UUID.randomUUID();
        String clientSecret = "made-up-client-secret-for-tests";
        Map<String, String> app = Map.of("clientId", clientId, "clientSecret", clientSecret);

        withBearer(firstToken).when().post("/api/v1/accounts/connect/x")
                .then().statusCode(422)
                .contentType("application/problem+json")
                .body("detail", containsString(PATH));

        withBearer(firstToken).contentType("application/json").body(app)
                .when().put(PATH)
                .then().statusCode(403)
                .body("type", equalTo("urn:ahem:problem:step-up-required"));
        withBearer(firstToken).header("X-Ahem-Totp", first.freshCode()).contentType("application/json").body(app)
                .when().put(PATH)
                .then().statusCode(200)
                .body("clientId", equalTo(clientId))
                .body(not(containsString(clientSecret)));

        withBearer(firstToken).when().get("/api/v1/me/network-apps")
                .then().statusCode(200)
                .body("clientId", equalTo(List.of(clientId)))
                .body(not(containsString(clientSecret)));
        withBearer(secondToken).when().get("/api/v1/me/network-apps")
                .then().statusCode(200)
                .body("$", empty());
        withBearer(secondToken).header("X-Ahem-Totp", second.freshCode())
                .when().delete(PATH)
                .then().statusCode(404)
                .contentType("application/problem+json");

        withBearer(firstToken).when().post("/api/v1/accounts/connect/x")
                .then().statusCode(200)
                .body("authorizationUrl", containsString("client_id=" + clientId));
        withBearer(firstToken).when().post("/api/v1/accounts/connect/x?app=instance")
                .then().statusCode(422);
        withBearer(secondToken).when().post("/api/v1/accounts/connect/x?app=own")
                .then().statusCode(422);

        ApiKeys.asAdmin().when().get("/api/v1/admin/audit?size=100")
                .then().statusCode(200)
                .body(containsString("NETWORK_APP_SAVED"))
                .body(not(containsString(clientSecret)));

        withBearer(firstToken).header("X-Ahem-Totp", first.freshCode())
                .when().delete(PATH)
                .then().statusCode(204);
    }

    @Test
    void theAccountsPageSavesAndRemovesTheAppOfTheSignedInUser() {
        TestUser user = TestUsers.create("approver");
        String session = user.signIn();
        String clientId = "web-app-" + UUID.randomUUID();
        String clientSecret = "made-up-web-client-secret";

        given().redirects().follow(false).cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", TestUsers.csrfOf(session, "/ui/accounts"))
                .formParam("network", "X")
                .formParam("clientId", clientId)
                .formParam("clientSecret", clientSecret)
                .when().post("/ui/accounts/app")
                .then().statusCode(303);
        given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/accounts")
                .then().statusCode(200)
                .contentType(containsString("text/html"))
                .body(containsString(clientId))
                .body(containsString("/ui/accounts/connect/X?app=own"))
                .body(not(containsString(clientSecret)));
        given().redirects().follow(false).cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", TestUsers.csrfOf(session, "/ui/accounts"))
                .formParam("network", "X")
                .when().post("/ui/accounts/app/delete")
                .then().statusCode(303);
        given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/accounts")
                .then().statusCode(200)
                .body(not(containsString(clientId)));
    }
}
