package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.ProblemBodies.withoutRequestId;
import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.support.TestUsers.withBearer;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.Problems;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.Code;
import dev.omatheusmesmo.ahem.support.TestUsers.Key;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import dev.omatheusmesmo.ahem.support.TestUsers.Tokens;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

/**
 * Two users on one instance. The bootstrap administrator owns everything that existed before, and every case
 * tries something of one user as the other.
 */
@QuarkusTest
class MultiUserTest {

    private static final Pattern GRANT_ID_PATTERN = Pattern.compile(
            "action=\"/ui/access/grants/revoke\"[^>]*>\\s*<input[^>]*>\\s*<input type=\"hidden\" name=\"id\" value=\"([^\"]+)\"");

    @Test
    void anInvitedEditorCannotApproveOrReachAdministrationOrSeeOtherUsers() {
        TestUser editor = TestUsers.create("editor");
        Tokens tokens = editor.authorize("editor");
        String bearer = tokens.accessToken();
        String anyId = UUID.randomUUID().toString();

        withBearer(bearer).when().get("/api/v1/me")
                .then().statusCode(200)
                .body("username", equalTo(editor.username()))
                .body("instanceRole", equalTo("USER"))
                .body("roleCeiling", equalTo("editor"))
                .body("roles", hasItem("editor"))
                .body("roles", not(hasItem("approver")))
                .body("roles", not(hasItem("instance-admin")));

        for (String path : List.of("/api/v1/publications/" + anyId + "/approve",
                "/api/v1/publications/" + anyId + "/publish-now", "/api/v1/publications/" + anyId + "/retry",
                "/api/v1/admin/vault/rotate", "/api/v1/admin/users/" + anyId + "/disable",
                "/api/v1/accounts/connect/linkedin")) {
            withBearer(bearer).when().post(path).then().statusCode(403);
        }
        for (String path : List.of("/api/v1/admin/users", "/api/v1/admin/users/" + editor.id(),
                "/api/v1/admin/invitations", "/api/v1/admin/audit", "/api/v1/admin/lockdown")) {
            withBearer(bearer).when().get(path).then().statusCode(403);
        }
        withBearer(bearer).contentType("application/json").body(Map.of("revokeApiKeys", false))
                .when().post("/api/v1/admin/lockdown").then().statusCode(403);
    }

    @Test
    void anApproverReachesApprovalButNotAdministration() {
        TestUser approver = TestUsers.create("approver");
        String bearer = approver.authorize("approver").accessToken();

        withBearer(bearer).when().post("/api/v1/publications/" + UUID.randomUUID() + "/approve")
                .then().statusCode(404);
        withBearer(bearer).when().get("/api/v1/admin/users").then().statusCode(403);
    }

    @Test
    void loweringTheCeilingTakesEffectOnTheNextRequestOfAnExistingKey() {
        TestUser user = TestUsers.create("approver");
        Tokens tokens = user.authorize("approver");
        Key key = user.createKey(tokens, "approver");
        withBearer(key.secret()).when().post("/api/v1/publications/" + UUID.randomUUID() + "/approve")
                .then().statusCode(404);

        changeCeiling(user.id(), "reader");

        withBearer(key.secret()).when().post("/api/v1/publications/" + UUID.randomUUID() + "/approve")
                .then().statusCode(403);
        withBearer(key.secret()).when().get("/api/v1/series").then().statusCode(200);
        createSeries(key.secret()).then().statusCode(403);
        withBearer(key.secret()).when().get("/api/v1/me")
                .then().statusCode(200).body("roles", equalTo(List.of("reader")));
        withBearer(tokens.accessToken()).when().get("/api/v1/me")
                .then().statusCode(200).body("roles", equalTo(List.of("reader")));

        changeCeiling(user.id(), "editor");

        createSeries(key.secret()).then().statusCode(201);
    }

    @Test
    void aKeyNeverCarriesMoreThanTheCredentialThatCreatesItAndAUserNeedsTotp() {
        TestUser user = TestUsers.create("approver");
        String reader = user.authorize("reader").accessToken();

        withBearer(reader).contentType("application/json")
                .body(Map.of("name", "no-code", "roles", List.of("reader")))
                .when().post("/api/v1/api-keys")
                .then().statusCode(403)
                .body("type", equalTo("urn:ahem:problem:step-up-required"));
        String code = user.freshCode();
        for (String role : List.of("editor", "approver", "admin")) {
            createKey(reader, code, "too-much", role)
                    .then().statusCode(403)
                    .body("type", not(equalTo("urn:ahem:problem:step-up-required")));
        }
        createKey(reader, code, "within-the-limit", "reader").then().statusCode(201);
        withBearer(reader).when().get("/api/v1/api-keys?size=100")
                .then().statusCode(200)
                .body("name", equalTo(List.of("within-the-limit")));
    }

    @Test
    void userBCannotSeeOrRevokeTheKeyOfUserA() {
        Key adminKey = createdByAdmin();
        TestUser intruder = TestUsers.create("approver");
        String bearer = intruder.authorize("approver").accessToken();

        withBearer(bearer).when().get("/api/v1/api-keys?size=100")
                .then().statusCode(200)
                .body("id", not(hasItem(adminKey.id().toString())));

        UUID missing = UUID.randomUUID();
        String foreign = deleteKey(bearer, intruder.freshCode(), adminKey.id());
        String absent = deleteKey(bearer, intruder.freshCode(), missing);
        assertEquals(withoutRequestId(Problems.withoutErrorId(absent.replace(missing.toString(), "ID"))),
                withoutRequestId(Problems.withoutErrorId(foreign.replace(adminKey.id().toString(), "ID"))));
        ApiKeys.withKey(adminKey.secret()).when().get("/api/v1/info").then().statusCode(200);
    }

    @Test
    void theAdministratorCannotRevokeTheKeyOfAnotherUser() {
        TestUser user = TestUsers.create("editor");
        Key key = user.createKey(user.authorize("editor"), "editor");

        ApiKeys.asAdmin().when().delete("/api/v1/api-keys/" + key.id()).then().statusCode(404);
        ApiKeys.asAdmin().when().get("/api/v1/api-keys?size=100")
                .then().statusCode(200).body("id", not(hasItem(key.id().toString())));
        withBearer(key.secret()).when().get("/api/v1/info").then().statusCode(200);
    }

    @Test
    void userBCannotRevokeTheGrantOfUserA() {
        TestUser owner = TestUsers.create("editor");
        Tokens tokens = owner.authorize("editor");
        String ownerPage = given().cookie(SESSION_COOKIE, owner.signIn())
                .when().get("/ui/access").then().statusCode(200).extract().asString();
        Matcher grant = GRANT_ID_PATTERN.matcher(ownerPage);
        assertTrue(grant.find());

        TestUser intruder = TestUsers.create("approver");
        String session = intruder.signIn();
        String csrf = TestUsers.csrfOf(session, "/ui/access");

        String foreign = revokeGrant(session, csrf, grant.group(1));
        String absent = revokeGrant(session, csrf, UUID.randomUUID().toString());

        assertEquals(Problems.withoutErrorId(absent), Problems.withoutErrorId(foreign));
        withBearer(tokens.accessToken()).when().get("/api/v1/info").then().statusCode(200);
    }

    @Test
    void disablingRevokesKeysGrantsAndCodesForGoodAndEnablingRestoresOnlySignIn() {
        TestUser user = TestUsers.create("editor");
        Tokens tokens = user.authorize("editor");
        Key key = user.createKey(tokens, "editor");
        Code pending = user.authorizationCode("editor");
        String session = user.signIn();
        withBearer(key.secret()).when().get("/api/v1/info").then().statusCode(200);

        ApiKeys.asAdmin().when().post("/api/v1/admin/users/" + user.id() + "/disable")
                .then().statusCode(200).body("status", equalTo("DISABLED"));

        assertRefused(key, tokens, pending, session);
        ApiKeys.asAdmin().when().get("/api/v1/admin/audit?size=100")
                .then().statusCode(200)
                .body("find { it.action == 'USER_DISABLED' && it.target.startsWith('" + user.id() + "') }.target",
                        allOf(containsString("API keys revoked: 1"), containsString("OAuth grants: 1"),
                                containsString("codes: 1")));

        ExtractableResponse<Response> disabled = user.postPassword(user.password());
        ExtractableResponse<Response> wrong = user.postPassword("wrong-password-wrong-password");
        ExtractableResponse<Response> unknown = given().redirects().follow(false)
                .formParam("j_username", "nobody-" + UUID.randomUUID())
                .formParam("j_password", "wrong-password-wrong-password")
                .when().post("/ui/j_security_check").then().extract();
        assertEquals(unknown.statusCode(), disabled.statusCode());
        assertEquals(unknown.header("Location"), disabled.header("Location"));
        assertEquals(unknown.header("Location"), wrong.header("Location"));
        assertEquals(withoutRequestId(unknown.asString()), withoutRequestId(disabled.asString()));

        ApiKeys.asAdmin().when().post("/api/v1/admin/users/" + user.id() + "/enable")
                .then().statusCode(200).body("status", equalTo("ACTIVE"));

        assertRefused(key, tokens, pending, session);
        given().cookie(SESSION_COOKIE, user.signIn())
                .when().get("/ui/dashboard").then().statusCode(200);
    }

    @Test
    void theLastActiveInstanceAdministratorCannotBeDisabled() {
        String adminId = ApiKeys.asAdmin().when().get("/api/v1/me")
                .then().statusCode(200)
                .body("instanceRole", equalTo("INSTANCE_ADMIN"))
                .body("roles", hasItem("instance-admin"))
                .extract().path("id");

        ApiKeys.asAdmin().when().post("/api/v1/admin/users/" + adminId + "/disable")
                .then().statusCode(409).contentType("application/problem+json");

        ApiKeys.asAdmin().when().get("/api/v1/me").then().statusCode(200);
    }

    @Test
    void anAdministratorKeyWithoutTheAdminRoleIsNotAnAdministrator() {
        String approverKey = ApiKeys.secretWith("approver");

        ApiKeys.withKey(approverKey).when().get("/api/v1/admin/users").then().statusCode(403);
        ApiKeys.withKey(approverKey).when().get("/api/v1/admin/audit").then().statusCode(403);
    }

    @Test
    void aPasswordChangeNeedsTheCurrentPasswordAndEndsWebSessions() {
        TestUser user = TestUsers.create("editor");
        String bearer = user.authorize("editor").accessToken();
        String session = user.signIn();
        String replacement = "another-long-test-only-passphrase";

        changePassword(bearer, user.freshCode(), "not-the-current-one", replacement).then().statusCode(422);
        changePassword(bearer, user.freshCode(), user.password(), replacement).then().statusCode(204);

        given().redirects().follow(false).cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard").then().statusCode(302);
        assertTrue(user.postPassword(user.password()).header("Location").contains("error=1"));
        assertTrue(user.postPassword(replacement).header("Location").endsWith("/ui/login/totp"));
    }

    @Test
    void auditEventsRecordTheActingUser() {
        TestUser user = TestUsers.create("editor");
        Key key = user.createKey(user.authorize("editor"), "editor");

        ApiKeys.asAdmin().when().get("/api/v1/admin/audit?size=100")
                .then().statusCode(200)
                .body("find { it.action == 'API_KEY_CREATED' && it.target == '" + key.id() + "' }.actorUserId",
                        equalTo(user.id().toString()));
    }

    @Test
    void theWebPagesOfAdministrationAreRefusedToAUserWithAPage() {
        TestUser editor = TestUsers.create("editor");
        String session = editor.signIn();

        for (String path : List.of("/ui/admin/users", "/ui/audit", "/ui/security/lockdown",
                "/ui/accounts/connect/LINKEDIN")) {
            given().redirects().follow(false).cookie(SESSION_COOKIE, session)
                    .when().get(path)
                    .then().statusCode(403)
                    .contentType(containsString("text/html"))
                    .body(containsString("Your role does not allow this"));
        }
        given().cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard")
                .then().statusCode(200)
                .body(not(containsString("href=\"/ui/audit\"")))
                .body(not(containsString("href=\"/ui/admin/users\"")));
        given().redirects().follow(false).cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", TestUsers.csrfOf(session, "/ui/security"))
                .formParam("id", UUID.randomUUID().toString())
                .formParam("action", "approve")
                .when().post("/ui/publication")
                .then().statusCode(403);
    }

    @Test
    void anEditorIsNotOfferedApproverOnTheConsentPageAndCannotForceIt() {
        TestUser editor = TestUsers.create("editor");
        String session = editor.signIn();
        String clientId = TestUsers.registerClient();

        String consent = TestUsers.consentPage(session, clientId, "approver").asString();

        assertFalse(consent.contains("value=\"approver\""));
        assertTrue(consent.contains("value=\"editor\""));
    }

    @Test
    void theAuditPageNamesTheOwnerOfAKeyThatActed() {
        TestUser user = TestUsers.create("editor");
        String bearer = user.authorize("editor").accessToken();
        String lookalike = "twin-" + UUID.randomUUID();
        String secret = createKey(bearer, user.freshCode(), lookalike, "editor")
                .then().statusCode(201).extract().path("key");
        createKey(secret, user.freshCode(), "second", "reader").then().statusCode(201);

        given().cookie(SESSION_COOKIE, adminSession())
                .when().get("/ui/audit")
                .then().statusCode(200)
                .body(containsString("api-key:" + lookalike + " <span class=\"ui-muted\">(user "
                        + user.username() + ")</span>"));
    }

    @Test
    void theAdministratorInvitesAndDisablesFromTheWebPage() {
        String session = adminSession();
        TestUser user = TestUsers.create("reader");
        String csrf = TestUsers.csrfOf(session, "/ui/admin/users");

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("email", "web-" + UUID.randomUUID() + "@example.org")
                .formParam("role", "editor")
                .when().post("/ui/admin/users/invite")
                .then().statusCode(200).body(containsString("/ui/invitation?token=ahmi_"));
        given().redirects().follow(false).cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .when().post("/ui/admin/users/" + user.id() + "/disable")
                .then().statusCode(303);
        ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + user.id())
                .then().statusCode(200).body("status", equalTo("DISABLED"));
        given().redirects().follow(false).cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .when().post("/ui/admin/users/" + user.id() + "/enable")
                .then().statusCode(303);
        ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + user.id())
                .then().statusCode(200).body("status", equalTo("ACTIVE"));
    }

    private static void assertRefused(Key key, Tokens tokens, Code pending, String session) {
        withBearer(key.secret()).when().get("/api/v1/info").then().statusCode(401);
        withBearer(tokens.accessToken()).when().get("/api/v1/info").then().statusCode(401);
        refresh(tokens).then().statusCode(400).body("error", equalTo("invalid_grant"));
        TestUsers.exchange(pending).then().statusCode(400).body("error", equalTo("invalid_grant"));
        given().redirects().follow(false).cookie(SESSION_COOKIE, session)
                .when().get("/ui/dashboard").then().statusCode(302);
    }

    private static String adminSession() {
        return given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302).extract().cookie(SESSION_COOKIE);
    }

    private static Key createdByAdmin() {
        ExtractableResponse<Response> created = ApiKeys.create("editor");
        return new Key(UUID.fromString(created.path("id")), created.path("key"));
    }

    private static void changeCeiling(UUID userId, String role) {
        ApiKeys.asAdmin()
                .contentType("application/json")
                .body(Map.of("role", role))
                .when().put("/api/v1/admin/users/" + userId + "/role-ceiling")
                .then().statusCode(200).body("roleCeiling", equalTo(role));
    }

    private static Response createSeries(String secret) {
        return withBearer(secret)
                .contentType("application/json")
                .body(Map.of("slug", "series-" + UUID.randomUUID(), "title", "Ceiling", "timezone", "UTC"))
                .when().post("/api/v1/series");
    }

    private static Response createKey(String bearer, String code, String name, String role) {
        return withBearer(bearer)
                .header("X-Ahem-Totp", code)
                .contentType("application/json")
                .body(Map.of("name", name, "roles", List.of(role)))
                .when().post("/api/v1/api-keys");
    }

    private static String deleteKey(String bearer, String code, UUID id) {
        return withBearer(bearer)
                .header("X-Ahem-Totp", code)
                .when().delete("/api/v1/api-keys/" + id)
                .then().statusCode(404)
                .extract().asString();
    }

    private static String revokeGrant(String session, String csrf, String grantId) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .formParam("id", grantId)
                .when().post("/ui/access/grants/revoke")
                .then().statusCode(404)
                .extract().asString();
    }

    private static Response refresh(Tokens tokens) {
        return given()
                .formParam("grant_type", "refresh_token")
                .formParam("refresh_token", tokens.refreshToken())
                .formParam("client_id", tokens.clientId())
                .when().post("/oauth/token");
    }

    private static Response changePassword(String bearer, String code, String current, String replacement) {
        return withBearer(bearer)
                .header("X-Ahem-Totp", code)
                .contentType("application/json")
                .body(Map.of("currentPassword", current, "newPassword", replacement))
                .when().put("/api/v1/me/password");
    }
}
