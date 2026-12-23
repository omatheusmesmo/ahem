package dev.omatheusmesmo.ahem.adapter.in.web;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.restassured.specification.RequestSpecification;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "linkedin-oauth")
@ConnectWireMock(restClient = "linkedin-api")
@TestProfile(ConnectionExpiryWebTest.RealLinkedInProfile.class)
class ConnectionExpiryWebTest {

    private static final int LIFETIME_DAYS = 3;

    WireMock wiremock;

    @Test
    void anExpiringConnectionIsShownWithAReconnectAndFlaggedInTheCalendar() {
        TestUser user = TestUsers.create("approver");
        String session = user.signIn();
        saveOwnApp(session);
        stubLinkedIn("li-subject-" + UUID.randomUUID());
        connect(session);

        String accounts = page(session, "/ui/accounts");
        String linkedIn = ConnectGuidanceWebTest.panel(accounts, "LINKEDIN");
        assertTrue(linkedIn.contains("You have to reconnect"), linkedIn);
        assertTrue(linkedIn.contains("This connection expires soon."), linkedIn);
        assertTrue(linkedIn.contains("href=\"/ui/accounts/connect/LINKEDIN?app=own\""), linkedIn);

        TestUsers.Key key = user.createKey(user.authorize("approver"), "editor");
        OffsetDateTime slot = OffsetDateTime.now(ZoneOffset.UTC).plusDays(LIFETIME_DAYS + 10);
        String series = scheduleLinkedInPost(key.secret(), slot);

        String calendar = page(session, "/ui/calendar?series=" + series + "&month=" + YearMonth.from(slot));
        assertTrue(calendar.contains("Connection expires"), calendar);
    }

    private void stubLinkedIn(String subject) {
        wiremock.register(post(urlEqualTo("/oauth/v2/accessToken"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"li-access\",\"expires_in\":" + LIFETIME_DAYS * 86_400
                                + ",\"scope\":\"openid profile w_member_social\"}")));
        wiremock.register(get(urlPathEqualTo("/v2/userinfo"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"sub\":\"" + subject + "\",\"name\":\"Expiring Member\"}")));
    }

    private static void saveOwnApp(String session) {
        given().redirects().follow(false).cookie(TestUsers.SESSION_COOKIE, session)
                .formParam("csrf-token", TestUsers.csrfOf(session, "/ui/accounts"))
                .formParam("network", "LINKEDIN")
                .formParam("clientId", "made-up-own-client")
                .formParam("clientSecret", "made-up-own-secret")
                .when().post("/ui/accounts/app")
                .then().statusCode(303).header("Location", containsString("saved=LINKEDIN"));
    }

    private static void connect(String session) {
        String authorize = given().redirects().follow(false).cookie(TestUsers.SESSION_COOKIE, session)
                .when().get("/ui/accounts/connect/LINKEDIN?app=own")
                .then().statusCode(303)
                .extract().header("Location");
        String state = Arrays.stream(URI.create(authorize).getRawQuery().split("&"))
                .filter(pair -> pair.startsWith("state="))
                .map(pair -> URLDecoder.decode(pair.substring("state=".length()), StandardCharsets.UTF_8))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No authorization URL: " + authorize));
        given().redirects().follow(false).cookie(TestUsers.SESSION_COOKIE, session)
                .queryParam("code", "li-code")
                .queryParam("state", state)
                .when().get("/oauth/callback/linkedin")
                .then().statusCode(303);
    }

    private static String scheduleLinkedInPost(String key, OffsetDateTime slot) {
        String series = "expiry-" + UUID.randomUUID().toString().substring(0, 8);
        api(key).body(Map.of("slug", series, "title", "Expiry", "timezone", "UTC"))
                .when().post("/api/v1/series")
                .then().statusCode(201);
        String post = api(key).body(Map.of("ordinal", 1, "slug", "p1", "title", "After the expiry"))
                .when().post("/api/v1/series/" + series + "/posts")
                .then().statusCode(201)
                .extract().path("id");
        String account = api(key).when().get("/api/v1/accounts")
                .then().statusCode(200)
                .extract().path("find { it.network == 'linkedin' }.id");
        String publication = api(key)
                .body(Map.of("postId", post, "accountId", account, "format", "LINKEDIN_POST",
                        "items", List.of(Map.of("position", 0, "text", "Planned after the expiry"))))
                .when().post("/api/v1/publications")
                .then().statusCode(201)
                .extract().path("id");
        api(key).body(Map.of("scheduledAt", slot.toString()))
                .when().post("/api/v1/publications/" + publication + "/schedule")
                .then().statusCode(200);
        return series;
    }

    private static RequestSpecification api(String key) {
        return TestUsers.withBearer(key).contentType("application/json");
    }

    private static String page(String session, String path) {
        return given().cookie(TestUsers.SESSION_COOKIE, session)
                .when().get(path)
                .then().statusCode(200)
                .extract().asString();
    }

    public static final class RealLinkedInProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher");
        }
    }
}
