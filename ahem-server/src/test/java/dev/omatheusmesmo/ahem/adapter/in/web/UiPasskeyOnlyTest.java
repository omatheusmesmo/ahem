package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.PAGE;
import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.webauthn4j.test.client.ClientPlatform;

import dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.Ceremony;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(UiPasskeyProfile.class)
class UiPasskeyOnlyTest {

    private static final String ENABLE = "/ui/security/passkeys/only/enable";
    private static final String DISABLE = "/ui/security/passkeys/only/disable";
    private static final String STEP_UP = "/ui/security/step-up";

    @Test
    void refusesEveryTotpCodeOfTheWebUiUntilItIsTurnedOff() {
        TestUser user = TestUsers.create("approver");
        ClientPlatform device = PasskeyWebSupport.device();
        String session = user.signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);
        session = PasskeyWebSupport.register(session, csrf, "Only", device);
        String elsewhere = user.signIn();

        session = toggle(session, csrf, ENABLE, "passkey-only-on");

        assertNotEquals(200, given().redirects().follow(false).cookie(SESSION_COOKIE, elsewhere)
                .when().get(PAGE).statusCode());
        assertTrue(PasskeyWebSupport.page(session).contains("Turn passkey only off"));
        assertAudited("PASSKEY_ONLY_ENABLED", user);

        String pending = PasskeySignInSupport.passwordStep(user);
        assertTrue(PasskeySignInSupport.page(pending).asString().contains("Passkey only is on"));
        ExtractableResponse<Response> refused = code(pending, user.freshCode());
        assertTrue(refused.header("Location").endsWith("?error=1"), refused.header("Location"));
        assertNull(refused.cookie(SESSION_COOKIE));

        Ceremony ceremony = PasskeySignInSupport.ceremony(pending);
        assertNotNull(PasskeySignInSupport
                .answer(pending, ceremony.challengeCookie(), PasskeyWebSupport.assertion(ceremony.options(), device))
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE));
        assertNotNull(user.signIn());

        String withCode = stepUp(session, csrf, user.freshCode());
        assertTrue(withCode.contains("error=1"), withCode);
        String withRecoveryCode = stepUp(session, csrf, user.recoveryCodes().remove());
        assertTrue(withRecoveryCode.endsWith(PAGE), withRecoveryCode);

        toggle(session, csrf, DISABLE, "passkey-only-off");
        assertAudited("PASSKEY_ONLY_DISABLED", user);
        assertNotNull(code(PasskeySignInSupport.passwordStep(user), user.freshCode()).cookie(SESSION_COOKIE));
    }

    @Test
    void refusesRestStepUpWithAndWithoutACode() {
        TestUser user = TestUsers.create("approver");
        String session = user.signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);
        session = PasskeyWebSupport.register(session, csrf, "Rest");
        toggle(session, csrf, ENABLE, "passkey-only-on");
        String token = user.authorize("reader").accessToken();
        Map<String, Object> key = Map.of("name", "test-" + UUID.randomUUID(), "roles", List.of("reader"));

        for (String header : List.of(user.freshCode(), "")) {
            String detail = TestUsers.withBearer(token)
                    .header("X-Ahem-Totp", header)
                    .contentType("application/json")
                    .body(key)
                    .when().post("/api/v1/api-keys")
                    .then().statusCode(403)
                    .extract().path("detail");

            assertTrue(detail.startsWith("Passkey only is on"), detail);
        }
    }

    @Test
    void needsAPasskeyAndKeepsTheLastOneWhileItIsOn() {
        TestUser user = TestUsers.create("approver");
        TestUser other = TestUsers.create("approver");
        String session = user.signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);
        PasskeyWebSupport.post(session, ENABLE, Map.of()).then().statusCode(403);
        assertFlash(PasskeyWebSupport.post(session, ENABLE, Map.of("csrf-token", csrf)), "passkey-only-refused");

        session = PasskeyWebSupport.register(session, csrf, "First");
        String first = PasskeyWebSupport.listedIds(session).getFirst();
        session = toggle(session, csrf, ENABLE, "passkey-only-on");

        assertFlash(PasskeyWebSupport.post(session, remove(first), Map.of("csrf-token", csrf)), "passkey-last-kept");
        assertEquals(List.of(first), PasskeyWebSupport.listedIds(session));

        session = PasskeyWebSupport.register(session, csrf, "Second");
        assertFlash(PasskeyWebSupport.post(session, remove(first), Map.of("csrf-token", csrf)), "passkey-removed");
        assertNotNull(code(PasskeySignInSupport.passwordStep(other), other.freshCode()).cookie(SESSION_COOKIE));
    }

    private static String remove(String id) {
        return "/ui/security/passkeys/" + id + "/remove";
    }

    private static String toggle(String session, String csrf, String path, String flash) {
        Response response = PasskeyWebSupport.post(session, path, Map.of("csrf-token", csrf));
        assertFlash(response, flash);
        return response.cookie(SESSION_COOKIE);
    }

    private static void assertFlash(Response response, String flash) {
        String location = response.then().statusCode(303).extract().header("Location");
        assertTrue(location.endsWith("flash=" + flash), location);
    }

    private static ExtractableResponse<Response> code(String pending, String code) {
        return given().redirects().follow(false)
                .cookie(PasskeySignInSupport.PENDING, pending)
                .formParam("code", code)
                .when().post(PasskeySignInSupport.SECOND_FACTOR)
                .then().statusCode(302)
                .extract();
    }

    private static String stepUp(String session, String csrf, String code) {
        return PasskeyWebSupport.post(session, STEP_UP, Map.of("csrf-token", csrf, "returnTo", PAGE, "code", code))
                .then().statusCode(303)
                .extract().header("Location");
    }

    private static void assertAudited(String action, TestUser user) {
        List<Map<String, Object>> events = ApiKeys.asAdmin()
                .queryParam("size", 100)
                .when().get("/api/v1/admin/audit")
                .then().statusCode(200)
                .extract().jsonPath().getList("$");
        assertTrue(events.stream().anyMatch(event -> action.equals(event.get("action"))
                && user.id().toString().equals(event.get("target"))
                && user.username().equals(event.get("actor"))), action);
    }
}
