package dev.omatheusmesmo.ahem.adapter.in.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ValidatableResponse;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(PastedTokenWebTest.RealInstagramProfile.class)
class PastedTokenWebTest {

    private static final String PATH = "/api/v1/accounts/connect/instagram/token";

    WireMock wiremock;

    @BeforeEach
    void resetStubs() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @Test
    void theApiConnectsWithAPastedTokenAfterASecondFactorAndNeverReturnsIt() {
        TestUser user = TestUsers.create("approver");
        String bearer = user.authorize("approver").accessToken();
        String externalId = stubIdentity("BUSINESS");
        String token = "made-up-pasted-" + UUID.randomUUID();

        TestUsers.withBearer(bearer).contentType("application/json").body(Map.of("token", token))
                .when().post(PATH)
                .then().statusCode(403)
                .contentType("application/problem+json");

        paste(user, bearer, token).statusCode(200)
                .body("externalId", equalTo(externalId))
                .body("network", equalTo("instagram"))
                .body(not(containsString(token)));
    }

    @Test
    void aPersonalAccountOrARefusedTokenConnectsNothing() {
        TestUser user = TestUsers.create("approver");
        String bearer = user.authorize("approver").accessToken();
        stubIdentity("PERSONAL");

        paste(user, bearer, "made-up-personal-token").statusCode(422)
                .contentType("application/problem+json")
                .body("detail", containsString("professional"));

        wiremock.resetMappings();
        wiremock.register(get(urlPathEqualTo("/v27.0/me")).willReturn(aResponse().withStatus(400)));
        paste(user, bearer, "made-up-revoked-token").statusCode(422)
                .contentType("application/problem+json")
                .body(not(containsString("made-up-revoked-token")));

        paste(user, bearer, "made-up broken token").statusCode(400)
                .contentType("application/problem+json")
                .body(not(containsString("broken")));

        TestUsers.withBearer(bearer).when().get("/api/v1/accounts")
                .then().statusCode(200)
                .body("$", hasSize(0));
    }

    @Test
    void aNetworkWithoutPastedTokensAnswersNotFound() {
        TestUser user = TestUsers.create("approver");
        String bearer = user.authorize("approver").accessToken();

        TestUsers.withBearer(bearer).header("X-Ahem-Totp", user.freshCode()).contentType("application/json")
                .body(Map.of("token", "made-up-token"))
                .when().post("/api/v1/accounts/connect/x/token")
                .then().statusCode(404)
                .contentType("application/problem+json");
    }

    @Test
    void theAccountsPageConnectsAndReconnectsThroughTheSameForm() {
        TestUser user = TestUsers.create("approver");
        String session = user.signIn();
        stubIdentity("MEDIA_CREATOR");
        String token = "made-up-pasted-" + UUID.randomUUID();

        String before = ConnectGuidanceWebTest.panel(accounts(session), "INSTAGRAM");
        assertTrue(before.contains("action=\"/ui/accounts/token\""), before);
        assertTrue(before.contains("public media address"), before);

        given().redirects().follow(false).cookie(TestUsers.SESSION_COOKIE, session)
                .formParam("csrf-token", TestUsers.csrfOf(session, "/ui/accounts"))
                .formParam("network", "INSTAGRAM")
                .formParam("token", token)
                .when().post("/ui/accounts/token")
                .then().statusCode(303)
                .header("Location", containsString("flash=token-connected"));

        String after = accounts(session);
        assertFalse(after.contains(token), after);
        String panel = ConnectGuidanceWebTest.panel(after, "INSTAGRAM");
        assertTrue(panel.contains("@pasted.ig"), panel);
        assertTrue(panel.contains("href=\"#paste-INSTAGRAM\""), panel);

        String id = TestUsers.withBearer(user.authorize("approver").accessToken())
                .when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("[0].id");
        given().redirects().follow(false).cookie(TestUsers.SESSION_COOKIE, session)
                .formParam("csrf-token", TestUsers.csrfOf(session, "/ui/accounts"))
                .formParam("id", id)
                .when().post("/ui/accounts/disconnect")
                .then().statusCode(303)
                .header("Location", containsString("flash=account-disconnected"));

        ApiKeys.asAdmin()
                .when().get("/api/v1/admin/audit?size=100")
                .then().statusCode(200)
                .body("findAll { it.action == 'ACCOUNT_CONNECTED' }.target", hasItem(id + " Instagram"))
                .body("findAll { it.action == 'ACCOUNT_DISCONNECTED' }.target", hasItem(id + " Instagram"))
                .body(not(containsString("pasted.ig")));
    }

    private static ValidatableResponse paste(TestUser user, String bearer, String token) {
        return TestUsers.withBearer(bearer)
                .header("X-Ahem-Totp", user.freshCode())
                .contentType("application/json")
                .body(Map.of("token", token))
                .when().post(PATH)
                .then();
    }

    private static String accounts(String session) {
        return given().cookie(TestUsers.SESSION_COOKIE, session)
                .when().get("/ui/accounts")
                .then().statusCode(200)
                .extract().asString();
    }

    private String stubIdentity(String accountType) {
        String externalId = "ig-pasted-" + UUID.randomUUID();
        wiremock.register(get(urlPathEqualTo("/v27.0/me"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"user_id\":\"" + externalId + "\",\"username\":\"pasted.ig\",\"account_type\":\""
                                + accountType + "\"}")));
        return externalId;
    }

    public static final class RealInstagramProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.rest-client.instagram-unified.url",
                    "http://localhost:${quarkus.wiremock.devservices.port}/unified",
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeNonRefreshableOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher");
        }
    }
}
