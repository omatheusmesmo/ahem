package dev.omatheusmesmo.ahem.adapter.in.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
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

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "instagram-oauth")
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(ConnectConfirmationWebTest.RealInstagramProfile.class)
class ConnectConfirmationWebTest {

    WireMock wiremock;

    @BeforeEach
    void resetStubs() {
        wiremock.resetMappings();
        wiremock.resetRequests();
    }

    @Test
    void theAccountsPageNamesTheAccountThatWasJustConnected() {
        TestUser user = TestUsers.create("approver");
        String state = startedState(user);
        String handle = stubInstagram();
        String session = user.signIn();

        String location = returnFromInstagram(session, state);

        assertTrue(location.contains("flash=account-connected&connected="), location);
        assertFalse(location.contains(handle), location);
        String confirmation = "Connected @" + handle + " on Instagram.";
        String page = page(session, location);
        assertTrue(page.contains(confirmation), page);

        String otherPage = page(TestUsers.create("approver").signIn(), location);
        assertFalse(otherPage.contains(handle), otherPage);
    }

    @Test
    void aRefusalForTheAccountLimitIsShownOnTheAccountsPage() {
        TestUser user = TestUsers.create("approver");
        String state = startedState(user);
        stubInstagram();
        String session = user.signIn();
        ApiKeys.asAdmin().contentType("application/json").body(Map.of("accounts", 0))
                .when().put("/api/v1/admin/users/" + user.id() + "/limits")
                .then().statusCode(200);

        String location = returnFromInstagram(session, state);

        String page = page(session, location);
        assertTrue(page.contains("All the accounts you may connect are in use."), page);
        assertTrue(page.contains("No connected accounts."), page);
    }

    private static String startedState(TestUser user) {
        String bearer = user.authorize("approver").accessToken();
        TestUsers.withBearer(bearer).header("X-Ahem-Totp", user.freshCode()).contentType("application/json")
                .body(Map.of("clientId", "made-up-app-" + UUID.randomUUID(), "clientSecret", "made-up-secret"))
                .when().put("/api/v1/me/network-apps/instagram")
                .then().statusCode(200);
        String url = TestUsers.withBearer(bearer)
                .when().post("/api/v1/accounts/connect/instagram")
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        return Arrays.stream(URI.create(url).getRawQuery().split("&"))
                .filter(pair -> pair.startsWith("state="))
                .map(pair -> URLDecoder.decode(pair.substring("state=".length()), StandardCharsets.UTF_8))
                .findFirst()
                .orElseThrow();
    }

    private static String returnFromInstagram(String session, String state) {
        return given().redirects().follow(false)
                .cookie(TestUsers.SESSION_COOKIE, session)
                .queryParam("code", "made-up-code")
                .queryParam("state", state)
                .when().get("/oauth/callback/instagram")
                .then().statusCode(303)
                .extract().header("Location");
    }

    private static String page(String session, String location) {
        URI target = URI.create(location);
        return given().urlEncodingEnabled(false)
                .cookie(TestUsers.SESSION_COOKIE, session)
                .when().get(target.getRawPath() + "?" + target.getRawQuery())
                .then().statusCode(200)
                .extract().asString();
    }

    private String stubInstagram() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String handle = "confirmed." + suffix;
        wiremock.register(post(urlEqualTo("/oauth/access_token"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"made-up-short\",\"user_id\":17841400000000000,"
                                + "\"permissions\":\"instagram_business_basic\"}")));
        wiremock.register(get(urlPathEqualTo("/access_token"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"made-up-long\",\"token_type\":\"bearer\","
                                + "\"expires_in\":5184000}")));
        wiremock.register(get(urlPathEqualTo("/v27.0/me"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"user_id\":\"ig-" + suffix + "\",\"username\":\"" + handle
                                + "\",\"account_type\":\"BUSINESS\"}")));
        return handle;
    }

    public static final class RealInstagramProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeNonRefreshableOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher");
        }
    }
}
