package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeySignInSupport.REFUSED;
import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.PAGE;
import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.webauthn4j.test.client.ClientPlatform;

import dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.Ceremony;
import dev.omatheusmesmo.ahem.domain.Passkey;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(UiPasskeyProfile.class)
class UiPasskeySignInTest {

    @Test
    void signsInWithAPasskeyAsTheSecondFactor() {
        Holder alice = holder();
        String pending = PasskeySignInSupport.passwordStep(alice.user());
        assertTrue(PasskeySignInSupport.page(pending).then().statusCode(200).extract().asString()
                .contains("Use a passkey"));

        ExtractableResponse<Response> page = PasskeySignInSupport.start(pending).then().statusCode(200).extract();
        assertTrue(page.header("Content-Security-Policy").contains("script-src 'self';"));
        assertTrue(page.header("Cache-Control").contains("no-store"));
        assertTrue(page.asString().contains("<script src=\"/ui/assets/passkey-assert.js\" defer></script>"));
        Ceremony ceremony = PasskeyWebSupport.ceremony(page);
        assertEquals(List.of(alice.credentialId()),
                JsonPath.from(ceremony.options()).getList("allowCredentials.id"));
        Map<String, String> answer = PasskeyWebSupport.assertion(ceremony.options(), alice.device());

        ExtractableResponse<Response> signedIn = PasskeySignInSupport
                .answer(pending, ceremony.challengeCookie(), answer)
                .then().statusCode(302)
                .extract();

        assertTrue(signedIn.header("Location").endsWith("/ui/dashboard"), signedIn.header("Location"));
        assertNull(signedIn.cookie("quarkus-credential"));
        assertEquals("", signedIn.cookie(PasskeySignInSupport.PENDING));
        String session = signedIn.cookie(SESSION_COOKIE);
        assertNotNull(session);
        PasskeyWebSupport.start(session, TestUsers.csrfOf(session, PAGE));
        assertAudited("LOGIN_SUCCESS", alice.user(), "SUCCESS");
        refused(PasskeySignInSupport.answer(pending, ceremony.challengeCookie(), answer));
    }

    @Test
    void refusesEveryWrongAssertionInTheSameWay() {
        Holder alice = holder();
        Holder mallory = holder();
        String pending = PasskeySignInSupport.passwordStep(alice.user());

        Ceremony foreign = PasskeySignInSupport.ceremony(pending);
        refused(PasskeySignInSupport.answer(pending, foreign.challengeCookie(), PasskeyWebSupport.assertion(
                foreign.options().replace(alice.credentialId(), mallory.credentialId()), mallory.device())));

        Ceremony handled = PasskeySignInSupport.ceremony(pending);
        Map<String, String> handle = PasskeyWebSupport.assertion(handled.options(), alice.device());
        handle.put("userHandle", PasskeyWebSupport.encode(Passkey.userHandle(mallory.user().id())));
        refused(PasskeySignInSupport.answer(pending, handled.challengeCookie(), handle));

        Ceremony signed = PasskeySignInSupport.ceremony(pending);
        Map<String, String> forged = PasskeyWebSupport.assertion(signed.options(), alice.device());
        forged.put("signature", PasskeyWebSupport.encode(new byte[70]));
        refused(PasskeySignInSupport.answer(pending, signed.challengeCookie(), forged));

        Ceremony unknown = PasskeySignInSupport.ceremony(pending);
        Map<String, String> madeUp = PasskeyWebSupport.assertion(unknown.options(), alice.device());
        String credential = PasskeyWebSupport.encode(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        madeUp.put("id", credential);
        madeUp.put("rawId", credential);
        refused(PasskeySignInSupport.answer(pending, unknown.challengeCookie(), madeUp));

        Ceremony partial = PasskeySignInSupport.ceremony(pending);
        refused(PasskeySignInSupport.answer(pending, partial.challengeCookie(), Map.of("passkey", "answer")));

        Ceremony tampered = PasskeySignInSupport.ceremony(pending);
        refused(PasskeySignInSupport.answer(pending, "AAAA" + tampered.challengeCookie(),
                PasskeyWebSupport.assertion(tampered.options(), alice.device())));

        ExtractableResponse<Response> error = given().redirects().follow(false)
                .cookie(PasskeySignInSupport.PENDING, pending)
                .queryParam("error", "passkey")
                .when().get(PasskeySignInSupport.SECOND_FACTOR)
                .then().statusCode(200)
                .extract();
        assertTrue(error.asString().contains("The passkey was not accepted."));
        assertFalse(error.asString().contains("The verification code was not accepted."));
    }

    @Test
    void aUserWithoutPasskeysGetsTheAnswerOfAWrongAssertion() {
        Holder other = holder();
        TestUser user = TestUsers.create("reader");
        String pending = PasskeySignInSupport.passwordStep(user);
        assertFalse(PasskeySignInSupport.page(pending).asString().contains("Use a passkey"));

        refused(PasskeySignInSupport.start(pending));
        String theirs = PasskeySignInSupport.passwordStep(other.user());
        Ceremony ceremony = PasskeySignInSupport.ceremony(theirs);
        refused(PasskeySignInSupport.answer(pending, ceremony.challengeCookie(),
                PasskeyWebSupport.assertion(ceremony.options(), other.device())));
    }

    @Test
    void locksTheAccountAfterRepeatedRefusalsAsACodeDoes() {
        Holder alice = holder();
        String pending = PasskeySignInSupport.passwordStep(alice.user());
        for (int attempt = 0; attempt < 5; attempt++) {
            refused(PasskeySignInSupport.answer(pending, "none", Map.of("passkey", "answer")));
        }

        Ceremony ceremony = PasskeySignInSupport.ceremony(pending);
        refused(PasskeySignInSupport.answer(pending, ceremony.challengeCookie(),
                PasskeyWebSupport.assertion(ceremony.options(), alice.device())));
        String recovery = given().redirects().follow(false)
                .cookie(PasskeySignInSupport.PENDING, pending)
                .formParam("code", alice.user().recoveryCodes().remove())
                .when().post(PasskeySignInSupport.SECOND_FACTOR)
                .then().statusCode(302)
                .extract().header("Location");
        assertTrue(recovery.endsWith("?error=1"), recovery);
        assertAudited("LOGIN_LOCKED", alice.user(), "DENIED");
    }

    @Test
    void needsThePasswordStepFirst() {
        ExtractableResponse<Response> answer = given().redirects().follow(false)
                .formParam("passkey", "start")
                .when().post(PasskeySignInSupport.SECOND_FACTOR)
                .then().statusCode(302)
                .extract();

        assertTrue(answer.header("Location").endsWith("/ui/login"), answer.header("Location"));
        assertNull(answer.cookie(PasskeyWebSupport.CHALLENGE_COOKIE));
    }

    private static void refused(Response response) {
        ExtractableResponse<Response> answer = response.then().statusCode(302).extract();
        assertTrue(answer.header("Location").endsWith(REFUSED), answer.header("Location"));
        assertNull(answer.cookie(SESSION_COOKIE));
    }

    private static Holder holder() {
        TestUser user = TestUsers.create("approver");
        ClientPlatform device = PasskeyWebSupport.device();
        String session = user.signIn();
        session = PasskeyWebSupport.register(session, TestUsers.csrfOf(session, PAGE), "Device", device);
        String options = PasskeyWebSupport.start(session, TestUsers.csrfOf(session, PAGE)).options();
        List<String> ids = JsonPath.from(options).getList("excludeCredentials.id");
        return new Holder(user, device, ids.getFirst());
    }

    private static void assertAudited(String action, TestUser user, String outcome) {
        List<Map<String, Object>> events = ApiKeys.asAdmin()
                .queryParam("size", 100)
                .when().get("/api/v1/admin/audit")
                .then().statusCode(200)
                .extract().jsonPath().getList("$");
        assertTrue(events.stream().anyMatch(event -> action.equals(event.get("action"))
                && "passkey".equals(event.get("target")) && outcome.equals(event.get("outcome"))
                && user.username().equals(event.get("actor"))), action);
    }

    private record Holder(TestUser user, ClientPlatform device, String credentialId) {
    }
}
