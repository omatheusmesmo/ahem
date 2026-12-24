package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(ConnectGuidanceWebTest.HttpsProfile.class)
class ConnectGuidanceWebTest {

    private static final String BASE_URL = "https://ahem.example.com";
    private static final String CLIENT_ID = "made-up-client-id";
    private static final String CLIENT_SECRET = "made-up-client-secret";

    public static final class HttpsProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "ahem.public-base-url", BASE_URL,
                    "ahem.networks.x.enabled", "false",
                    "ahem.networks.x.client-id", "",
                    "ahem.networks.x.client-secret", "",
                    "ahem.networks.linkedin.enabled", "true",
                    "ahem.networks.linkedin.client-id", "",
                    "ahem.networks.linkedin.client-secret", "",
                    "ahem.networks.instagram.enabled", "true",
                    "ahem.networks.instagram.client-id", CLIENT_ID,
                    "ahem.networks.instagram.client-secret", CLIENT_SECRET);
        }
    }

    @Test
    void aDisabledNetworkListsEveryMissingVariableWithItsCallbackAndGuide() {
        String panel = panel(administratorPage(), "X");

        assertTrue(panel.contains("<code>AHEM_NETWORKS_X_ENABLED</code>"), panel);
        assertTrue(panel.contains("<code>AHEM_NETWORKS_X_CLIENT_ID</code>"), panel);
        assertTrue(panel.contains("<code>AHEM_NETWORKS_X_CLIENT_SECRET</code>"), panel);
        assertTrue(panel.contains(">" + BASE_URL + "/oauth/callback/x</code>"), panel);
        assertTrue(panel.contains("https://docs.ahem.omatheusmesmo.dev/docs/networks/x/"), panel);
        assertFalse(panel.contains("AHEM_PUBLIC_BASE_URL"), panel);
        assertFalse(panel.contains("/ui/accounts/connect/X"), panel);
    }

    @Test
    void anEnabledNetworkWithoutCredentialsAsksForThemOnly() {
        String panel = panel(administratorPage(), "LINKEDIN");

        assertFalse(panel.contains("AHEM_NETWORKS_LINKEDIN_ENABLED"), panel);
        assertTrue(panel.contains("<code>AHEM_NETWORKS_LINKEDIN_CLIENT_ID</code>"), panel);
        assertTrue(panel.contains("<code>AHEM_NETWORKS_LINKEDIN_CLIENT_SECRET</code>"), panel);
        assertFalse(panel.contains("/ui/accounts/connect/LINKEDIN"), panel);
    }

    @Test
    void aReadyNetworkOffersConnectAndShowsNoSettings() {
        String html = administratorPage();
        String panel = panel(html, "INSTAGRAM");

        assertTrue(panel.contains("href=\"/ui/accounts/connect/INSTAGRAM\""), panel);
        assertTrue(panel.contains("set by environment variables."), panel);
        assertFalse(panel.contains("Only the administrator connects with it."), panel);
        assertFalse(panel(html, "X").contains("set by environment variables"), html);
        assertFalse(panel.contains("AHEM_"), panel);
        assertFalse(panel.contains("network-callback"), panel);
        assertFalse(html.contains(CLIENT_ID), html);
        assertFalse(html.contains(CLIENT_SECRET), html);
    }

    @Test
    void anotherUserOnlyHearsThatTheAdministratorHasToEnableTheNetwork() {
        String html = given().cookie(TestUsers.SESSION_COOKIE, TestUsers.create("editor").signIn())
                .when().get("/ui/accounts")
                .then().statusCode(200).extract().asString();

        assertTrue(panel(html, "X").contains("The administrator has to enable this network."), html);
        assertFalse(panel(html, "INSTAGRAM").contains("The administrator has to enable"), html);
        assertTrue(panel(html, "INSTAGRAM").contains("Only the administrator connects with it."), html);
        assertFalse(html.contains("AHEM_"), html);
        assertFalse(html.contains(BASE_URL), html);
    }

    @Test
    void aBlockMeantForOneNetworkShowsOnThatPanelOnly() {
        String html = given().cookie(TestUsers.SESSION_COOKIE, TestUsers.create("approver").signIn())
                .when().get("/ui/accounts")
                .then().statusCode(200).extract().asString();
        String instagram = panel(html, "INSTAGRAM");
        String youTube = panel(html, "YOUTUBE");
        String linkedIn = panel(html, "LINKEDIN");

        assertTrue(instagram.contains("API setup with unified login"), instagram);
        assertTrue(instagram.contains("name=\"configurationId\""), instagram);
        assertTrue(youTube.contains("YouTube API use disclosures:"), youTube);
        assertFalse(youTube.contains("configurationId"), youTube);
        assertFalse(linkedIn.contains("configurationId"), linkedIn);
        assertFalse(instagram.contains("YouTube API use disclosures:"), instagram);
        assertFalse(linkedIn.contains("YouTube API use disclosures:"), linkedIn);
    }

    static String panel(String html, String network) {
        Matcher panel = Pattern.compile("id=\"network-" + network + "\"(.*?)</section>", Pattern.DOTALL).matcher(html);
        assertTrue(panel.find(), html);
        return panel.group(1);
    }

    static String administratorSession() {
        return given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(TestUsers.SESSION_COOKIE);
    }

    private static String administratorPage() {
        return given().cookie(TestUsers.SESSION_COOKIE, administratorSession())
                .when().get("/ui/accounts")
                .then().statusCode(200).extract().asString();
    }
}
