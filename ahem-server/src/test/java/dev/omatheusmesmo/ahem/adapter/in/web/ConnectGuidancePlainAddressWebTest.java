package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.ConnectGuidanceWebTest.administratorSession;
import static dev.omatheusmesmo.ahem.adapter.in.web.ConnectGuidanceWebTest.panel;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.endsWith;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(ConnectGuidancePlainAddressWebTest.PlainAddressProfile.class)
class ConnectGuidancePlainAddressWebTest {

    public static final class PlainAddressProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "ahem.public-base-url", "http://ahem.example.com/",
                    "ahem.public-media.base-url", "https://media.example.com",
                    "ahem.networks.youtube.enabled", "true",
                    "ahem.networks.youtube.client-id", "made-up-client-id",
                    "ahem.networks.youtube.client-secret", "made-up-client-secret");
        }
    }

    @Test
    void anAddressWithoutHttpsIsNamedAsMissing() {
        String html = given().cookie(TestUsers.SESSION_COOKIE, administratorSession())
                .when().get("/ui/accounts")
                .then().statusCode(200).extract().asString();
        String youtube = panel(html, "YOUTUBE");

        assertTrue(youtube.contains("YouTube accepts only an https callback address"), youtube);
        assertTrue(youtube.contains("Set AHEM_PUBLIC_BASE_URL to the https address"), youtube);
        assertFalse(youtube.contains("AHEM_NETWORKS_"), youtube);
        assertTrue(youtube.contains("value=\"http://ahem.example.com/oauth/callback/youtube\""), youtube);
        assertTrue(youtube.contains("href=\"/ui/accounts/connect/YOUTUBE\""), youtube);
        assertFalse(html.contains("made-up-client"), html);
        assertFalse(panel(html, "INSTAGRAM").contains("downloads your images and videos from the public media address"), html);
    }

    @Test
    void aRefusedCallbackAddressStopsBeforeTheNetwork() {
        given().redirects().follow(false).cookie(TestUsers.SESSION_COOKIE, administratorSession())
                .when().get("/ui/accounts/connect/YOUTUBE")
                .then().statusCode(303)
                .header("Location", endsWith("/ui/accounts?flash=connect-blocked"));
    }
}
