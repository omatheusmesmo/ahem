package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.support.TestUsers.withBearer;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ExtractableResponse;
import io.restassured.response.Response;

@QuarkusTest
class UiSettingsTest {

    private static final String PAGE = "/ui/settings";
    private static final String WEBHOOK = "https://93.184.216.34/hook-path";
    private static final String NO_WEBHOOK = "No webhook is configured.";
    private static final String HAS_WEBHOOK = "A webhook is configured.";
    private static final Pattern KEY = Pattern.compile("class=\"api-key-secret\">(ahm_[^<]+)<");

    @Test
    void savingOneSettingKeepsTheOtherAndNobodyElseSeesIt() {
        TestUser first = TestUsers.create("approver");
        TestUser second = TestUsers.create("approver");
        String session = first.signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);

        post(session, "/ui/settings/webhook", Map.of("csrf-token", csrf, "url", WEBHOOK, "secret",
                UUID.randomUUID().toString()), 303);
        post(session, "/ui/settings/budget", Map.of("csrf-token", csrf, "budget", "7.50"), 303);
        page(session).then().body(containsString(HAS_WEBHOOK), containsString("Your budget is 7.5 USD."),
                not(containsString("hook-path")));

        post(session, "/ui/settings/webhook", Map.of("csrf-token", csrf, "url", WEBHOOK), 303);
        page(session).then().body(containsString("Your budget is 7.5 USD."), containsString(HAS_WEBHOOK));

        for (String refused : List.of("-1", "1e9", "1000001", "abc")) {
            post(session, "/ui/settings/budget", Map.of("csrf-token", csrf, "budget", refused), 303);
        }
        post(session, "/ui/settings/webhook", Map.of("csrf-token", csrf, "url", "https://127.0.0.1/inside"), 303);
        post(session, "/ui/settings/webhook", Map.of("csrf-token", csrf, "url", WEBHOOK, "secret", "short"), 303);
        page(session).then().body(containsString("Your budget is 7.5 USD."), containsString(HAS_WEBHOOK));

        page(second.signIn()).then().body(containsString("You have not set a budget."), containsString(NO_WEBHOOK));

        post(session, "/ui/settings/webhook/remove", Map.of("csrf-token", csrf), 303);
        page(session).then().body(containsString("Your budget is 7.5 USD."), containsString(NO_WEBHOOK));
        post(session, "/ui/settings/budget", Map.of("csrf-token", csrf, "budget", ""), 303);
        page(session).then().body(containsString("You have not set a budget."));
    }

    @Test
    void everyFormRefusesTheTokenOfAnotherSession() {
        TestUser user = TestUsers.create("approver");
        String session = user.signIn();
        String foreign = TestUsers.csrfOf(user.signIn(), PAGE);

        for (String path : List.of("/ui/settings/budget", "/ui/settings/webhook", "/ui/settings/webhook/remove",
                "/ui/settings/password", "/ui/access/keys/create", "/ui/access/keys/revoke")) {
            ExtractableResponse<Response> refused = post(session, path, Map.of("csrf-token", foreign, "budget", "3",
                    "url", WEBHOOK, "name", "forged", "role", "reader"), 303);
            assertTrue(refused.header("Location").contains("/ui/error"), path);
        }
        page(session).then().body(containsString("You have not set a budget."), containsString(NO_WEBHOOK));
        given().cookie(SESSION_COOKIE, session).when().get("/ui/access")
                .then().statusCode(200).body(not(containsString("forged")));
    }

    @Test
    void aReaderIsOfferedNoFormThatWouldBeRefused() {
        TestUser reader = TestUsers.create("reader");
        String session = reader.signIn();

        page(session).then().body(containsString("Usage and limits"), containsString("/ui/settings/password"),
                not(containsString("/ui/settings/budget")), not(containsString("/ui/settings/webhook")));
        String csrf = TestUsers.csrfOf(session, PAGE);
        post(session, "/ui/settings/budget", Map.of("csrf-token", csrf, "budget", "3"), 403);
        post(session, "/ui/settings/webhook", Map.of("csrf-token", csrf, "url", WEBHOOK), 403);
        post(session, "/ui/settings/webhook/remove", Map.of("csrf-token", csrf), 403);

        given().cookie(SESSION_COOKIE, session).when().get("/ui/access")
                .then().statusCode(200)
                .body(containsString("<option value=\"reader\">"), not(containsString("<option value=\"editor\">")));
        post(session, "/ui/access/keys/create",
                Map.of("csrf-token", csrf, "name", "too-much", "role", "approver"), 303);
        given().cookie(SESSION_COOKIE, session).when().get("/ui/access")
                .then().statusCode(200).body(not(containsString("too-much")));
    }

    @Test
    void anApiKeyIsShownOnceAndOnlyItsOwnerCanRevokeIt() {
        TestUser owner = TestUsers.create("approver");
        TestUser intruder = TestUsers.create("approver");
        String session = owner.signIn();
        String name = "web-key-" + UUID.randomUUID();

        String created = post(session, "/ui/access/keys/create", Map.of("csrf-token",
                TestUsers.csrfOf(session, "/ui/access"), "name", name, "role", "editor", "expiresInDays", "2"), 200)
                .asString();
        Matcher secret = KEY.matcher(created);
        assertTrue(secret.find(), created);
        String key = secret.group(1);
        given().cookie(SESSION_COOKIE, session).when().get("/ui/access")
                .then().statusCode(200).body(containsString(name), not(containsString(key)));
        String id = withBearer(key).when().get("/api/v1/api-keys")
                .then().statusCode(200)
                .extract().path("find { it.name == '" + name + "' }.id");

        String other = intruder.signIn();
        post(other, "/ui/access/keys/revoke",
                Map.of("csrf-token", TestUsers.csrfOf(other, "/ui/access"), "id", id), 404);
        withBearer(key).when().get("/api/v1/me").then().statusCode(200);

        post(session, "/ui/access/keys/revoke",
                Map.of("csrf-token", TestUsers.csrfOf(session, "/ui/access"), "id", id), 303);
        withBearer(key).when().get("/api/v1/me").then().statusCode(401);
    }

    @Test
    void aDeveloperAppAndItsRedirectUrlBelongToOneUser() {
        TestUser owner = TestUsers.create("approver");
        TestUser intruder = TestUsers.create("approver");
        String session = owner.signIn();
        String clientId = "own-app-" + UUID.randomUUID();
        post(session, "/ui/accounts/app", Map.of("csrf-token", TestUsers.csrfOf(session, "/ui/accounts"), "network",
                "X", "clientId", clientId, "clientSecret", "made-up-client-secret"), 303);

        String other = intruder.signIn();
        given().cookie(SESSION_COOKIE, other).when().get("/ui/accounts")
                .then().statusCode(200)
                .body(containsString("/oauth/callback/x\""), not(containsString(clientId)));
        post(other, "/ui/accounts/app/delete",
                Map.of("csrf-token", TestUsers.csrfOf(other, "/ui/accounts"), "network", "X"), 404);
        given().cookie(SESSION_COOKIE, session).when().get("/ui/accounts")
                .then().statusCode(200).body(containsString(clientId));
    }

    @Test
    void changingThePasswordEndsTheSessionAndReplacesTheOldOne() {
        TestUser user = TestUsers.create("reader");
        String session = user.signIn();
        String csrf = TestUsers.csrfOf(session, PAGE);
        String replacement = "another-test-only-passphrase-" + UUID.randomUUID();

        post(session, "/ui/settings/password", Map.of("csrf-token", csrf, "currentPassword", user.password(),
                "newPassword", replacement, "confirmPassword", replacement + "x"), 303);
        page(session).then().statusCode(200);

        ExtractableResponse<Response> changed = post(session, "/ui/settings/password", Map.of("csrf-token", csrf,
                "currentPassword", user.password(), "newPassword", replacement, "confirmPassword", replacement), 303);
        assertTrue(changed.header("Location").endsWith("/ui/login"), changed.header("Location"));
        given().redirects().follow(false).cookie(SESSION_COOKIE, session).when().get(PAGE)
                .then().statusCode(302);
        assertTrue(user.postPassword(replacement).header("Location").endsWith("/ui/login/totp"));
        assertEquals(user.postPassword("wrong-password-wrong-password").header("Location"),
                user.postPassword(user.password()).header("Location"));
    }

    private static Response page(String session) {
        return given().cookie(SESSION_COOKIE, session).when().get(PAGE);
    }

    private static ExtractableResponse<Response> post(String session, String path, Map<String, String> form,
            int status) {
        return given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .contentType("application/x-www-form-urlencoded")
                .formParams(form)
                .when().post(path)
                .then().statusCode(status)
                .extract();
    }
}
