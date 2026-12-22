package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.assertSignedIn;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.assertSignedOut;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.sessionId;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebSessionSupport.signIn;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;

@QuarkusTest
class WebSessionTest {

    private static final String ADMIN_SESSIONS = "/api/v1/admin/sessions";

    @Test
    void revokingOneSessionFromTheSecurityPageLeavesTheOtherWorking() {
        String agent = "second-" + UUID.randomUUID();
        String kept = signIn("kept-" + UUID.randomUUID());
        String revoked = signIn(agent);
        String id = sessionId(kept, agent);

        assertEquals(303, signOutSession(kept, id).statusCode());

        assertSignedOut(revoked);
        assertSignedIn(kept);
        String page = securityPage(kept);
        assertFalse(page.contains(agent));
        assertTrue(page.contains("(this session)"));
    }

    @Test
    void signingOutTheCurrentSessionFromTheListEndsIt() {
        String agent = "current-" + UUID.randomUUID();
        String session = signIn(agent);

        assertEquals(303, signOutSession(session, sessionId(session, agent)).statusCode());

        assertSignedOut(session);
    }

    @Test
    void signingOutEndsThatSessionOnly() {
        String left = signIn("left-" + UUID.randomUUID());
        String stays = signIn("stays-" + UUID.randomUUID());

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, left)
                .formParam("csrf-token", TestUsers.csrfOf(left, "/ui/security"))
                .when().post("/ui/logout")
                .then().statusCode(303);

        assertSignedOut(left);
        assertSignedIn(stays);
    }

    @Test
    void signOutEverywhereEndsEverySession() {
        TestUsers.TestUser user = TestUsers.create("reader");
        String first = user.signIn();
        String second = user.signIn();

        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, first)
                .formParam("csrf-token", TestUsers.csrfOf(first, "/ui/security"))
                .when().post("/ui/security/sign-out-everywhere")
                .then().statusCode(303);

        assertSignedOut(first);
        assertSignedOut(second);
        assertTrue(listed(user.id()).isEmpty());
    }

    @Test
    void aUserCannotSeeOrRevokeTheSessionsOfAnotherUser() {
        String agent = "victim-" + UUID.randomUUID();
        String victim = signIn(agent);
        String victimId = sessionId(victim, agent);
        String other = TestUsers.create("approver").signIn();

        assertFalse(securityPage(other).contains(agent));
        signOutSession(other, victimId);

        assertSignedIn(victim);
    }

    @Test
    void anAdministratorListsAndRevokesOverRest() {
        String agent = "rest-" + UUID.randomUUID();
        TestUsers.TestUser user = TestUsers.create("reader");
        String revoked = user.signIn();
        String kept = signIn(agent);

        List<Map<String, Object>> ofUser = listed(user.id());
        assertEquals(1, ofUser.size());
        assertEquals(user.username(), ofUser.getFirst().get("username"));
        String id = (String) ofUser.getFirst().get("id");

        ApiKeys.asAdmin().when().delete(ADMIN_SESSIONS + "/" + id).then().statusCode(204);

        assertSignedOut(revoked);
        assertSignedIn(kept);
        assertTrue(listed(user.id()).isEmpty());
        assertTrue(ApiKeys.asAdmin().when().get("/api/v1/admin/audit?size=100")
                .then().statusCode(200)
                .extract().jsonPath().getList("findAll { it.action == 'SESSION_REVOKED' }.target")
                .contains(id));
        ApiKeys.asAdmin().when().delete(ADMIN_SESSIONS + "/" + UUID.randomUUID()).then().statusCode(404);
    }

    @Test
    void onlyAnAdministratorReachesTheRestEndpoints() {
        TestUsers.TestUser user = TestUsers.create("approver");
        TestUsers.Tokens tokens = user.authorize("approver");

        TestUsers.withBearer(tokens.accessToken()).when().get(ADMIN_SESSIONS).then().statusCode(403);
        TestUsers.withBearer(tokens.accessToken()).when().delete(ADMIN_SESSIONS + "/" + UUID.randomUUID())
                .then().statusCode(403);
    }

    private static List<Map<String, Object>> listed(UUID userId) {
        return ApiKeys.asAdmin()
                .queryParam("userId", userId.toString())
                .when().get(ADMIN_SESSIONS)
                .then().statusCode(200)
                .extract().jsonPath().getList("$");
    }

    private static String securityPage(String session) {
        return given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/security")
                .then().statusCode(200)
                .extract().asString();
    }

    private static Response signOutSession(String session, String id) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", TestUsers.csrfOf(session, "/ui/security"))
                .when().post("/ui/security/sessions/" + id + "/sign-out");
    }
}
