package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.ADMIN_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.ADMIN_USERNAME;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.DeviceSignIns;
import dev.omatheusmesmo.ahem.support.DeviceSignIns.DeviceSignIn;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
class DeviceAuthorizationFlowTest {

    @Test
    void metadataAdvertisesTheDeviceGrant() {
        given()
                .when().get("/.well-known/oauth-authorization-server")
                .then()
                .statusCode(200)
                .body("device_authorization_endpoint", endsWith("/oauth/device_authorization"))
                .body("grant_types_supported", hasItem("urn:ietf:params:oauth:grant-type:device_code"));
    }

    @Test
    void anApprovedDeviceGetsTokensExactlyOnce() {
        String clientId = TestUsers.registerClient();
        ExtractableResponse<Response> issued = DeviceSignIns.request(clientId, "editor")
                .then()
                .statusCode(200)
                .header("Cache-Control", "no-store")
                .body("device_code", startsWith("ahdc_"))
                .body("user_code", matchesPattern("[BCDFGHJKLMNPQRSTVWXZ]{4}-[BCDFGHJKLMNPQRSTVWXZ]{4}"))
                .body("verification_uri", endsWith("/ui/device"))
                .body("verification_uri_complete", nullValue())
                .body("expires_in", equalTo(600))
                .body("interval", equalTo(10))
                .extract();
        String userCode = issued.path("user_code");
        String deviceCode = issued.path("device_code");

        given().redirects().follow(false)
                .when().get("/ui/device")
                .then()
                .statusCode(302)
                .header("Location", containsString("/ui/login"));

        String session = adminSession();
        String typed = userCode.replace("-", " ").toLowerCase(Locale.ROOT);
        DeviceSignIns.lookUp(session, typed)
                .then()
                .statusCode(200)
                .body(containsString(userCode))
                .body(containsString("multi-user-"))
                .body(containsString("value=\"editor\" checked"));
        DeviceSignIns.decide(session, typed, "approve", "editor")
                .then()
                .statusCode(200)
                .body(containsString("Signed in."));

        ExtractableResponse<Response> tokens = DeviceSignIns.poll(clientId, deviceCode)
                .then()
                .statusCode(200)
                .header("Cache-Control", "no-store")
                .body("scope", equalTo("editor"))
                .body("refresh_token", startsWith("ahr_"))
                .extract();

        TestUsers.withBearer(tokens.path("access_token"))
                .when().get("/api/v1/info")
                .then()
                .statusCode(200);
        given()
                .formParam("grant_type", "refresh_token")
                .formParam("refresh_token", tokens.<String> path("refresh_token"))
                .formParam("client_id", clientId)
                .when().post("/oauth/token")
                .then()
                .statusCode(200);
        DeviceSignIns.poll(clientId, deviceCode)
                .then()
                .statusCode(400)
                .body("error", equalTo("invalid_grant"));
        DeviceSignIns.lookUp(session, userCode)
                .then()
                .statusCode(400)
                .body(containsString("not waiting for a sign-in"));
        assertAudited("OAUTH_DEVICE_APPROVED", clientId);
    }

    @Test
    void aPendingDeviceIsToldToWaitAndThenToSlowDown() {
        DeviceSignIn signIn = DeviceSignIns.start("reader");

        signIn.poll().then().statusCode(400).body("error", equalTo("authorization_pending"));
        signIn.poll().then()
                .statusCode(400)
                .body("error", equalTo("slow_down"))
                .body("error_description", containsString("15 seconds"));
        DeviceSignIns.poll(TestUsers.registerClient(), signIn.deviceCode())
                .then()
                .statusCode(400)
                .body("error", equalTo("invalid_grant"));
        DeviceSignIns.poll(signIn.clientId(), "ahdc_0000000000000000000000000000000000000000000")
                .then()
                .statusCode(400)
                .body("error", equalTo("invalid_grant"));
    }

    @Test
    void aDeniedDeviceGetsNothingAndItsCodeIsSpent() {
        DeviceSignIn signIn = DeviceSignIns.start("reader");
        String session = adminSession();

        DeviceSignIns.decide(session, signIn.userCode(), "deny", "reader")
                .then()
                .statusCode(200)
                .body(containsString("Denied."));

        signIn.poll().then().statusCode(400).body("error", equalTo("access_denied"));
        DeviceSignIns.decide(session, signIn.userCode(), "approve", "reader")
                .then()
                .statusCode(400)
                .body(containsString("not waiting for a sign-in"));
        assertAudited("OAUTH_DEVICE_DENIED", signIn.clientId());
    }

    @Test
    void aDecisionWithoutTheCsrfTokenIsRefused() {
        DeviceSignIn signIn = DeviceSignIns.start("reader");

        given().redirects().follow(false)
                .cookie(TestUsers.SESSION_COOKIE, adminSession())
                .formParam("code", signIn.userCode())
                .formParam("decision", "approve")
                .formParam("role", "reader")
                .when().post("/ui/device/decision")
                .then()
                .statusCode(403);

        signIn.poll().then().body("error", equalTo("authorization_pending"));
    }

    @Test
    void aUserCannotGrantMoreThanTheirOwnRole() {
        TestUser reader = TestUsers.create("reader");
        String session = reader.signIn();
        DeviceSignIn signIn = DeviceSignIns.start("approver");

        DeviceSignIns.lookUp(session, signIn.userCode())
                .then()
                .statusCode(200)
                .body(containsString("value=\"reader\" checked"))
                .body(not(containsString("value=\"editor\"")))
                .body(not(containsString("value=\"approver\"")));
        DeviceSignIns.decide(session, signIn.userCode(), "approve", "editor")
                .then()
                .statusCode(400)
                .body(containsString("Your account cannot grant the editor role."));

        signIn.poll().then().body("error", equalTo("authorization_pending"));
    }

    @Test
    void oneClientCanOnlyHaveAFewSignInsWaiting() {
        String clientId = TestUsers.registerClient();
        for (int waiting = 0; waiting < 5; waiting++) {
            DeviceSignIns.request(clientId, "reader").then().statusCode(200);
        }

        DeviceSignIns.request(clientId, "reader")
                .then()
                .statusCode(503)
                .body("error", equalTo("temporarily_unavailable"));
    }

    @Test
    void anUnknownClientCannotStartASignIn() {
        DeviceSignIns.request("ahc_unknown", "reader")
                .then()
                .statusCode(400)
                .body("error", equalTo("invalid_client"));
    }

    private static String cachedAdminSession;

    private static String adminSession() {
        if (cachedAdminSession == null) {
            cachedAdminSession = given().redirects().follow(false)
                    .formParam("j_username", ADMIN_USERNAME)
                    .formParam("j_password", ADMIN_PASSWORD)
                    .when().post("/ui/j_security_check")
                    .then().statusCode(302)
                    .extract().cookie(TestUsers.SESSION_COOKIE);
        }
        return cachedAdminSession;
    }

    private static void assertAudited(String action, String clientId) {
        List<Map<String, Object>> events = ApiKeys.asAdmin()
                .queryParam("size", 100)
                .when().get("/api/v1/admin/audit")
                .then().statusCode(200)
                .extract().jsonPath().getList("$");
        assertTrue(events.stream()
                .anyMatch(event -> action.equals(event.get("action")) && clientId.equals(event.get("target"))),
                action);
    }
}
