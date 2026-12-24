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
    void onlyAnInstagramAppKeepsAConfigurationId() {
        TestUser user = TestUsers.create("approver");
        String token = user.authorize("approver").accessToken();
        Map<String, String> app = Map.of("clientId", "meta-app-id", "clientSecret", "made-up-secret",
                "configurationId", "made-up-config-id");

        withBearer(token).header("X-Ahem-Totp", user.freshCode()).contentType("application/json").body(app)
                .when().put(PATH)
                .then().statusCode(422);
        withBearer(token).header("X-Ahem-Totp", user.freshCode()).contentType("application/json").body(app)
                .when().put("/api/v1/me/network-apps/instagram")
                .then().statusCode(200)
                .body("configurationId", equalTo("made-up-config-id"));
        withBearer(token).when().get("/api/v1/me/network-apps")
                .then().statusCode(200)
                .body("find { it.network == 'instagram' }.configurationId", equalTo("made-up-config-id"));
    }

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
    void aValueThatTookMoreThanItselfIntoThePasteIsRefusedAndNeverEchoed() {
        TestUser user = TestUsers.create("approver");
        String token = user.authorize("approver").accessToken();
        String pasted = "Client Secret: made-up-pasted-value";

        withBearer(token).header("X-Ahem-Totp", user.freshCode()).contentType("application/json")
                .body(Map.of("clientId", "made-up-id", "clientSecret", pasted))
                .when().put(PATH)
                .then().statusCode(400)
                .contentType("application/problem+json")
                .body(not(containsString("made-up-pasted-value")));

        String session = user.signIn();
        given().redirects().follow(false).cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", TestUsers.csrfOf(session, "/ui/accounts"))
                .formParam("network", "X")
                .formParam("clientId", "made-up-id")
                .formParam("clientSecret", pasted)
                .when().post("/ui/accounts/app")
                .then().statusCode(303)
                .header("Location", containsString("flash=app-malformed"));

        withBearer(token).when().get("/api/v1/me/network-apps")
                .then().statusCode(200)
                .body("$", empty());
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
                .then().statusCode(303)
                .header("Location", containsString("/ui/accounts?saved=X&flash=app-saved"));
        given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/accounts?saved=X")
                .then().statusCode(200)
                .body(containsString("Continue to X authorization"));
        given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/accounts?saved=LINKEDIN")
                .then().statusCode(200)
                .body(not(containsString("authorization</a>")));
        given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/accounts")
                .then().statusCode(200)
                .contentType(containsString("text/html"))
                .body(not(containsString("authorization</a>")))
                .body(containsString("href=\"https://console.x.com\""))
                .body(containsString("href=\"https://www.linkedin.com/developers/apps\""))
                .body(containsString("href=\"https://developers.facebook.com/apps/\""))
                .body(containsString("href=\"https://console.developers.google.com/auth/clients\""))
                .body(containsString("https://docs.ahem.omatheusmesmo.dev/docs/networks/x/"))
                .body(containsString("/oauth/callback/x\""))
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
