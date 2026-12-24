package dev.omatheusmesmo.ahem.adapter.in.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ValidatableResponse;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "x-api")
@ConnectWireMock(restClient = "google-oauth")
@ConnectWireMock(restClient = "youtube-api")
@ConnectWireMock(restClient = "instagram-oauth")
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(IdentityRefusedWebTest.RealProviders.class)
class IdentityRefusedWebTest {

    private static final String REFUSED = "accepted the sign-in but refused to say which account it is";

    WireMock wiremock;

    @BeforeEach
    void stubTokenEndpoints() {
        wiremock.resetMappings();
        String tokens = "{\"access_token\":\"made-up-access\",\"refresh_token\":\"made-up-refresh\","
                + "\"expires_in\":3600}";
        wiremock.register(post(urlPathEqualTo("/token")).willReturn(json(200, tokens)));
        wiremock.register(post(urlPathEqualTo("/2/oauth2/token")).willReturn(json(200, tokens)));
        wiremock.register(post(urlPathEqualTo("/oauth/access_token"))
                .willReturn(json(200, "{\"access_token\":\"made-up-short\",\"user_id\":1}")));
        wiremock.register(get(urlPathEqualTo("/access_token")).willReturn(json(200, tokens)));
    }

    @Test
    void aYouTubeApiThatIsNotEnabledIsNamed() {
        stubChannels(403, googleError("accessNotConfigured"));
        List<String> before = accountIds();

        returnFrom("youtube")
                .statusCode(400)
                .contentType(containsString("text/html"))
                .body(containsString("YouTube was not connected"))
                .body(containsString(REFUSED))
                .body(containsString("the YouTube Data API v3 is not enabled for the Google Cloud project"))
                .body(containsString("/docs/networks/youtube/"))
                .body(not(containsString("made-up")))
                .body(not(containsString("accessNotConfigured")));

        assertEquals(before, accountIds());
    }

    @Test
    void anUnknownReasonNamesTheUsualCauses() {
        stubChannels(403, googleError("made-up-reason"));

        returnFrom("youtube")
                .statusCode(400)
                .body(containsString(REFUSED))
                .body(containsString("This usually means that the YouTube Data API v3 is not enabled"))
                .body(not(containsString("made-up")));
    }

    @Test
    void aGoogleAccountWithoutAChannelIsNotAGatewayError() {
        stubChannels(200, "{}");
        List<String> before = accountIds();

        returnFrom("youtube")
                .statusCode(400)
                .body(containsString("has no channel"));

        assertEquals(before, accountIds());
    }

    @Test
    void aRefusalOfAnotherNetworkIsExplainedToo() {
        wiremock.register(get(urlPathEqualTo("/2/users/me"))
                .willReturn(json(403, "{\"title\":\"made-up-title\",\"detail\":\"made-up-detail\"}")));
        List<String> before = accountIds();

        returnFrom("x")
                .statusCode(400)
                .body(containsString("X was not connected"))
                .body(containsString(REFUSED))
                .body(containsString("/docs/networks/x/"))
                .body(not(containsString("made-up")));

        assertEquals(before, accountIds());
    }

    @Test
    void aRefusedInstagramLookupIsExplainedToo() {
        wiremock.register(get(urlPathMatching("/v[0-9.]+/me"))
                .willReturn(json(403, "{\"error\":{\"message\":\"made-up-message\",\"code\":10}}")));
        List<String> before = accountIds();

        returnFrom("instagram")
                .statusCode(400)
                .body(containsString("Instagram was not connected"))
                .body(containsString(REFUSED))
                .body(containsString("/docs/networks/instagram/"))
                .body(not(containsString("made-up")));

        assertEquals(before, accountIds());
    }

    @Test
    void aClientThatIsNotABrowserGetsAProblemThatIsNotAGatewayError() {
        stubChannels(403, googleError("accessNotConfigured"));

        given().queryParam("state", startedState("youtube")).queryParam("code", "made-up-code")
                .when().get("/oauth/callback/youtube")
                .then()
                .statusCode(400)
                .contentType("application/problem+json")
                .body(not(containsString("made-up")));
    }

    @Test
    void aFailureOfTheNetworkStaysAGatewayError() {
        stubChannels(500, "{}");

        returnFrom("youtube").statusCode(502);
    }

    private void stubChannels(int status, String body) {
        wiremock.register(get(urlPathEqualTo("/youtube/v3/channels")).willReturn(json(status, body)));
    }

    private static ResponseDefinitionBuilder json(int status, String body) {
        return aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody(body);
    }

    private static String googleError(String reason) {
        return "{\"error\":{\"code\":403,\"message\":\"made-up-message\",\"errors\":[{\"domain\":\"usageLimits\","
                + "\"reason\":\"" + reason + "\",\"message\":\"made-up-message\"}]}}";
    }

    private static ValidatableResponse returnFrom(String network) {
        return given().accept("text/html,application/xhtml+xml")
                .queryParam("state", startedState(network))
                .queryParam("code", "made-up-code")
                .when().get("/oauth/callback/" + network)
                .then();
    }

    private static List<String> accountIds() {
        List<String> ids = new ArrayList<>();
        List<String> page;
        int number = 0;
        do {
            page = ApiKeys.asAdmin()
                    .queryParam("page", number++)
                    .queryParam("size", 100)
                    .when().get("/api/v1/accounts")
                    .then().statusCode(200)
                    .extract().path("id");
            ids.addAll(page);
        } while (page.size() == 100);
        return ids;
    }

    private static String startedState(String network) {
        String url = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/" + network)
                .then().statusCode(200)
                .extract().path("authorizationUrl");
        return Arrays.stream(URI.create(url).getRawQuery().split("&"))
                .filter(pair -> pair.startsWith("state="))
                .map(pair -> URLDecoder.decode(pair.substring("state=".length()), StandardCharsets.UTF_8))
                .findFirst()
                .orElseThrow();
    }

    /** The test profile replaces the providers with fakes, so this one puts the real ones back. */
    public static final class RealProviders implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakePublisher,dev.omatheusmesmo.ahem.support.FakeOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.support.FakeNonRefreshableOAuthProvider",
                    "ahem.networks.youtube.enabled", "true",
                    "ahem.networks.youtube.client-id", "fake-google-client",
                    "ahem.networks.youtube.client-secret", "fake-google-secret");
        }
    }
}
