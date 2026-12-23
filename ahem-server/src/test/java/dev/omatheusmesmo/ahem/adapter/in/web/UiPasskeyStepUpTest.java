package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.PAGE;
import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.START;
import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.webauthn4j.test.client.ClientPlatform;

import dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.Ceremony;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(UiPasskeyStepUpProfile.class)
class UiPasskeyStepUpTest {

    private static final String STEP_UP = "/ui/security/step-up";

    @Test
    void addingAndRemovingAskForTheSecondFactorOnceItIsStale() {
        String session = TestUsers.create("approver").signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);
        session = PasskeyWebSupport.register(session, csrf, "Kept");
        String id = PasskeyWebSupport.listedIds(session).getFirst();
        Ceremony ceremony = PasskeyWebSupport.start(session, csrf);
        Map<String, String> answer = PasskeyWebSupport.answer(ceremony, csrf, "Too late");

        WebStepUpSupport.waitPastStepUpWindow();

        asksForStepUp(PasskeyWebSupport.post(session, START, Map.of("csrf-token", csrf)));
        asksForStepUp(PasskeyWebSupport.finish(session, ceremony, answer));
        asksForStepUp(PasskeyWebSupport.post(session, "/ui/security/passkeys/" + id + "/remove",
                Map.of("csrf-token", csrf)));
        asksForStepUp(PasskeyWebSupport.post(session, "/ui/security/passkeys/only/enable",
                Map.of("csrf-token", csrf)));
        asksForStepUp(PasskeyWebSupport.post(session, "/ui/security/passkeys/only/disable",
                Map.of("csrf-token", csrf)));
        assertEquals(List.of(id), PasskeyWebSupport.listedIds(session));
    }

    @Test
    void aPasskeyRefreshesTheStepUpOfTheWebSession() {
        TestUser user = TestUsers.create("approver");
        ClientPlatform device = PasskeyWebSupport.device();
        String session = user.signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);
        session = PasskeyWebSupport.register(session, csrf, "Stepping", device);

        WebStepUpSupport.waitPastStepUpWindow();

        asksForStepUp(PasskeyWebSupport.post(session, START, Map.of("csrf-token", csrf)));
        assertTrue(given().cookie(SESSION_COOKIE, session).when().get(STEP_UP)
                .then().statusCode(200).extract().asString().contains("Use a passkey"));
        Map<String, String> begin = Map.of("csrf-token", csrf, "passkey", "start", "returnTo", PAGE);
        PasskeyWebSupport.post(session, STEP_UP, Map.of("passkey", "start", "returnTo", PAGE))
                .then().statusCode(403);

        ExtractableResponse<Response> page = PasskeyWebSupport.post(session, STEP_UP, begin)
                .then().statusCode(200).extract();
        assertTrue(page.header("Content-Security-Policy").contains("script-src 'self';"));
        Ceremony ceremony = PasskeyWebSupport.ceremony(page);
        Map<String, String> forged = withTarget(PasskeyWebSupport.assertion(ceremony.options(), device), csrf);
        forged.put("signature", PasskeyWebSupport.encode(new byte[70]));
        String refused = stepUp(session, ceremony, forged).then().statusCode(303).extract().header("Location");
        assertTrue(refused.contains("error=passkey"), refused);
        asksForStepUp(PasskeyWebSupport.post(session, START, Map.of("csrf-token", csrf)));

        Ceremony again = PasskeyWebSupport.ceremony(PasskeyWebSupport.post(session, STEP_UP, begin)
                .then().statusCode(200).extract());
        Map<String, String> answer = withTarget(PasskeyWebSupport.assertion(again.options(), device), csrf);
        Map<String, String> foreignToken = new HashMap<>(answer);
        foreignToken.put("csrf-token", "none");
        stepUp(session, again, foreignToken).then().statusCode(403);
        ExtractableResponse<Response> verified = stepUp(session, again, answer).then().statusCode(303).extract();

        assertTrue(verified.header("Location").endsWith(PAGE), verified.header("Location"));
        String renewed = verified.cookie(SESSION_COOKIE);
        PasskeyWebSupport.start(renewed, csrf);
        List<Map<String, Object>> events = ApiKeys.asAdmin().queryParam("size", 100)
                .when().get("/api/v1/admin/audit").then().statusCode(200)
                .extract().jsonPath().getList("$");
        assertTrue(events.stream().anyMatch(event -> "STEP_UP_VERIFIED".equals(event.get("action"))
                && "passkey".equals(event.get("target")) && user.username().equals(event.get("actor"))));
    }

    @Test
    void anotherUsersPasskeyDoesNotStepUp() {
        ClientPlatform theirs = PasskeyWebSupport.device();
        String other = TestUsers.create("approver").signIn();
        other = PasskeyWebSupport.register(other, TestUsers.csrfOf(other, PAGE), "Theirs", theirs);
        String theirId = JsonPath.from(PasskeyWebSupport.start(other, TestUsers.csrfOf(other, PAGE)).options())
                .getString("excludeCredentials[0].id");
        String session = TestUsers.create("approver").signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);
        session = PasskeyWebSupport.register(session, csrf, "Mine");
        Ceremony ceremony = PasskeyWebSupport.ceremony(PasskeyWebSupport
                .post(session, STEP_UP, Map.of("csrf-token", csrf, "passkey", "start", "returnTo", PAGE))
                .then().statusCode(200).extract());
        String mine = JsonPath.from(ceremony.options()).getString("allowCredentials[0].id");

        String location = stepUp(session, ceremony, withTarget(
                PasskeyWebSupport.assertion(ceremony.options().replace(mine, theirId), theirs), csrf))
                .then().statusCode(303).extract().header("Location");

        assertTrue(location.contains("error=passkey"), location);
    }

    private static Map<String, String> withTarget(Map<String, String> assertion, String csrf) {
        Map<String, String> fields = new HashMap<>(assertion);
        fields.put("csrf-token", csrf);
        fields.put("returnTo", PAGE);
        return fields;
    }

    private static Response stepUp(String session, Ceremony ceremony, Map<String, String> fields) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .cookie(PasskeyWebSupport.CHALLENGE_COOKIE, ceremony.challengeCookie())
                .contentType("application/x-www-form-urlencoded")
                .formParams(fields)
                .when().post(STEP_UP);
    }

    private static void asksForStepUp(Response response) {
        String location = response.then().statusCode(303).extract().header("Location");
        assertTrue(location.contains("/ui/security/step-up?returnTo="), location);
    }
}
