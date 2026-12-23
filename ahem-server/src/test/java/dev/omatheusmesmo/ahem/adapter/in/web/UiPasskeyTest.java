package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.FINISH;
import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.PAGE;
import static dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.START;
import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.web.PasskeyWebSupport.Ceremony;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.path.json.JsonPath;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
@TestProfile(UiPasskeyProfile.class)
class UiPasskeyTest {

    private static final String CSP = "Content-Security-Policy";

    @Test
    void registersListsAndRemovesAPasskey() {
        TestUser user = TestUsers.create("reader");
        String session = user.signIn();
        String elsewhere = user.signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);
        assertTrue(PasskeyWebSupport.page(session).contains("No passkey is registered."));

        Ceremony first = PasskeyWebSupport.start(session, csrf);
        JsonPath options = JsonPath.from(first.options());
        assertEquals(user.username(), options.getString("user.name"));
        assertEquals(PasskeyWebSupport.encode(ByteBuffer.allocate(16)
                .putLong(user.id().getMostSignificantBits())
                .putLong(user.id().getLeastSignificantBits())
                .array()), options.getString("user.id"));
        assertTrue(options.getList("excludeCredentials").isEmpty());
        Map<String, String> answer = PasskeyWebSupport.answer(first, csrf, "Laptop <1>");
        ExtractableResponse<Response> added = PasskeyWebSupport.finish(session, first, answer)
                .then().statusCode(303)
                .extract();

        assertTrue(added.header("Location").endsWith(PAGE + "?flash=passkey-added"));
        String renewed = added.cookie(SESSION_COOKIE);
        refused(session);
        refused(elsewhere);
        String listed = PasskeyWebSupport.page(renewed);
        assertTrue(listed.contains("Laptop &lt;1&gt;"), listed);
        assertTrue(listed.contains("<td data-label=\"Host\">localhost</td>"), listed);
        assertTrue(listed.contains("hybrid, internal"), listed);
        String id = PasskeyWebSupport.listedIds(renewed).getFirst();
        assertAudited("PASSKEY_REGISTERED", id, user);

        assertEquals(List.of(answer.get("id")), JsonPath.from(PasskeyWebSupport.start(renewed, csrf).options())
                .getList("excludeCredentials.id"));

        ExtractableResponse<Response> removed = PasskeyWebSupport
                .post(renewed, "/ui/security/passkeys/" + id + "/remove", Map.of("csrf-token", csrf))
                .then().statusCode(303)
                .extract();

        assertTrue(removed.header("Location").endsWith(PAGE + "?flash=passkey-removed"));
        refused(renewed);
        assertTrue(PasskeyWebSupport.listedIds(removed.cookie(SESSION_COOKIE)).isEmpty());
        assertAudited("PASSKEY_REMOVED", id, user);
    }

    @Test
    void anotherUsersPasskeyAnswersLikeAMissingOne() {
        TestUser owner = TestUsers.create("approver");
        String session = owner.signIn();
        session = PasskeyWebSupport.register(session, TestUsers.csrfOf(session, PAGE), "Mine");
        String id = PasskeyWebSupport.listedIds(session).getFirst();
        String intruder = TestUsers.create("approver").signIn();
        Map<String, String> token = Map.of("csrf-token", TestUsers.csrfOf(intruder, PAGE));

        String foreign = PasskeyWebSupport.post(intruder, "/ui/security/passkeys/" + id + "/remove", token)
                .then().statusCode(404)
                .extract().asString();
        UUID unknown = UUID.randomUUID();
        String missing = PasskeyWebSupport.post(intruder, "/ui/security/passkeys/" + unknown + "/remove", token)
                .then().statusCode(404)
                .extract().asString();

        assertEquals(comparable(missing, unknown.toString()), comparable(foreign, id));
        assertFalse(PasskeyWebSupport.page(intruder).contains("Mine"));
        assertEquals(List.of(id), PasskeyWebSupport.listedIds(session));
    }

    @Test
    void refusesEveryFormWithoutTheTokenOfTheSession() {
        TestUser user = TestUsers.create("approver");
        String session = user.signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);
        String foreign = TestUsers.csrfOf(user.signIn(), PAGE);
        Ceremony ceremony = PasskeyWebSupport.start(session, csrf);

        PasskeyWebSupport.post(session, START, Map.of("csrf-token", foreign)).then().statusCode(403);
        PasskeyWebSupport.finish(session, ceremony, PasskeyWebSupport.answer(ceremony, foreign, "Forged"))
                .then().statusCode(403);
        PasskeyWebSupport.post(session, "/ui/security/passkeys/" + UUID.randomUUID() + "/remove",
                Map.of("csrf-token", foreign)).then().statusCode(403);
        assertTrue(PasskeyWebSupport.listedIds(session).isEmpty());
    }

    @Test
    void addsNothingForAReplayedAnswerOrABlankName() {
        String session = TestUsers.create("approver").signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);
        Ceremony unnamed = PasskeyWebSupport.start(session, csrf);
        notAdded(PasskeyWebSupport.finish(session, unnamed, PasskeyWebSupport.answer(unnamed, csrf, "   ")));
        Ceremony ceremony = PasskeyWebSupport.start(session, csrf);
        Map<String, String> answer = PasskeyWebSupport.answer(ceremony, csrf, "Once");
        String renewed = PasskeyWebSupport.finish(session, ceremony, answer)
                .then().statusCode(303)
                .extract().cookie(SESSION_COOKIE);

        notAdded(PasskeyWebSupport.finish(renewed, ceremony, answer));
        notAdded(PasskeyWebSupport.post(renewed, FINISH, Map.of("csrf-token", csrf)));

        assertEquals(1, PasskeyWebSupport.listedIds(renewed).size());
    }

    @Test
    void onlyThePagesOfACeremonyMayRunAScript() {
        String session = TestUsers.create("approver").signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);

        ExtractableResponse<Response> ceremony = PasskeyWebSupport.post(session, START, Map.of("csrf-token", csrf))
                .then().statusCode(200)
                .extract();
        assertEquals(1, ceremony.headers().getValues(CSP).size());
        assertTrue(ceremony.header(CSP).contains("script-src 'self';"), ceremony.header(CSP));
        assertTrue(ceremony.header("Cache-Control").contains("no-store"));
        assertTrue(ceremony.asString().contains("<script src=\"/ui/assets/passkey-register.js\" defer></script>"));

        for (String path : List.of(PAGE, "/ui/dashboard", "/ui/settings", "/ui/login",
                START + "/", "/ui/security/passkeys/no-such-page")) {
            ExtractableResponse<Response> other = given().redirects().follow(false)
                    .cookie(SESSION_COOKIE, session)
                    .when().get(path)
                    .then().extract();
            assertEquals(1, other.headers().getValues(CSP).size(), path);
            assertTrue(other.header(CSP).contains("script-src 'none'"), path);
            assertFalse(other.asString().contains("<script"), path);
        }
        assertTrue(PasskeyWebSupport.post(session, FINISH, Map.of("csrf-token", csrf))
                .then().extract().header(CSP).contains("script-src 'none'"));
        for (String path : List.of(PAGE + "/step-up", "/ui/login/totp")) {
            ExtractableResponse<Response> page = given().redirects().follow(false)
                    .cookie(SESSION_COOKIE, session)
                    .when().get(path)
                    .then().extract();
            assertEquals(1, page.headers().getValues(CSP).size(), path);
            assertTrue(page.header(CSP).contains("script-src 'self';"), path);
        }
        given().when().get("/ui/assets/passkey-register.js").then().statusCode(200);
        given().when().get("/ui/assets/passkey-assert.js").then().statusCode(200);
    }

    @Test
    void aCookieOfTheExtensionOpensNoPasskeyRoute() {
        String session = TestUsers.create("approver").signIn();
        String cookie = PasskeyWebSupport.start(session, TestUsers.csrfOf(session, PAGE)).challengeCookie();

        for (String path : List.of(START, FINISH, "/ui/security/passkeys/" + UUID.randomUUID() + "/remove")) {
            ExtractableResponse<Response> answer = given().redirects().follow(false)
                    .cookie("quarkus-credential", cookie)
                    .contentType("application/x-www-form-urlencoded")
                    .formParam("csrf-token", "none")
                    .when().post(path)
                    .then().statusCode(302)
                    .extract();
            assertTrue(answer.header("Location").contains("/ui/login"), path);
        }
    }

    @Test
    void needsAnEnrolledAuthenticatorApp() {
        String session = given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
        String page = PasskeyWebSupport.page(session);
        assertTrue(page.contains("Enrol an authenticator app before you add a passkey."), page);
        assertFalse(page.contains("action=\"" + START + "\""));

        String location = PasskeyWebSupport
                .post(session, START, Map.of("csrf-token", TestUsers.csrfOf(session, PAGE)))
                .then().statusCode(303)
                .extract().header("Location");

        assertTrue(location.endsWith("flash=passkey-needs-totp"), location);
    }

    private static void refused(String session) {
        String location = given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .when().get(PAGE)
                .then().statusCode(302)
                .extract().header("Location");
        assertTrue(location.contains("/ui/"), location);
    }

    private static void notAdded(Response response) {
        String location = response.then().statusCode(303).extract().header("Location");
        assertTrue(location.endsWith("flash=passkey-not-added"), location);
    }

    private static String comparable(String page, String id) {
        Matcher errorId = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
                .matcher(page.replace(id, "ID"));
        return errorId.replaceAll("REF").replaceAll("name=\"csrf-token\" value=\"[^\"]*\"", "TOKEN");
    }

    private static void assertAudited(String action, String target, TestUser user) {
        List<Map<String, Object>> events = ApiKeys.asAdmin()
                .queryParam("size", 100)
                .when().get("/api/v1/admin/audit")
                .then().statusCode(200)
                .extract().jsonPath().getList("$");
        assertTrue(events.stream().anyMatch(event -> action.equals(event.get("action"))
                && target.equals(event.get("target")) && user.username().equals(event.get("actor"))), action);
    }
}
