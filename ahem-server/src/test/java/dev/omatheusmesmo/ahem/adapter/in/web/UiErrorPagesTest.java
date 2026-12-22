package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;
import io.restassured.response.ValidatableResponse;

@QuarkusTest
class UiErrorPagesTest {

    private static final String SESSION_COOKIE = "ahem-session";
    private static final String ERROR_ID = "(?s).*errorId: <code>[0-9a-f-]{36}</code>.*";

    @Test
    void theErrorPageShowsOnlyItsOwnTextForAKnownCode() {
        String session = login();

        assertPage(given().cookie(SESSION_COOKIE, session)
                .queryParam("code", "not-found")
                .queryParam("message", "injected-text")
                .when().get("/ui/error"), 404)
                .body(containsString("Page not found"))
                .body(not(containsString("injected-text")));
        assertPage(given().cookie(SESSION_COOKIE, session)
                .queryParam("code", "injected-code")
                .when().get("/ui/error"), 400)
                .body(not(containsString("injected-code")));
    }

    @Test
    void aFlashThatIsNotAKnownCodeIsNotShown() {
        given().cookie(SESSION_COOKIE, login())
                .queryParam("flash", "injected-text")
                .when().get("/ui/publications")
                .then().statusCode(200)
                .body(not(containsString("injected-text")));
    }

    @Test
    void unknownAddressesRecordsAndValuesAreAnsweredWithAPage() {
        String session = login();

        assertPage(given().cookie(SESSION_COOKIE, session).when().get("/ui/no-such-page"), 404)
                .body(containsString("Page not found"));
        assertPage(given().cookie(SESSION_COOKIE, session)
                .queryParam("id", UUID.randomUUID().toString())
                .when().get("/ui/publication"), 404)
                .body(containsString("Page not found"));
        assertPage(given().cookie(SESSION_COOKIE, session)
                .queryParam("status", "NO_SUCH_STATUS")
                .when().get("/ui/publications"), 400);
        assertPage(given().cookie(SESSION_COOKIE, session)
                .queryParam("month", "not-a-month")
                .when().get("/ui/calendar"), 400);
    }

    @Test
    void aConfirmationOfAnUnknownActionDoesNotRepeatIt() {
        assertPage(given().cookie(SESSION_COOKIE, login())
                .queryParam("id", UUID.randomUUID().toString())
                .queryParam("action", "injected-text")
                .when().get("/ui/publication/confirm"), 400)
                .body(not(containsString("injected-text")));
    }

    @Test
    void aFormWithoutItsTokenIsRefusedWithAPage() {
        assertPage(given().cookie(SESSION_COOKIE, login())
                .formParam("csrf-token", "forged-token")
                .when().post("/ui/logout"), 403)
                .body(containsString("Form out of date"))
                .body(containsString("ui-nav"));
    }

    @Test
    void anonymousRefusalsCarryAnErrorIdWithoutTheSiteNavigation() {
        assertPage(given().redirects().follow(false)
                .header("Sec-Fetch-Site", "cross-site")
                .formParam("j_username", "anyone")
                .formParam("j_password", "not-the-password")
                .when().post("/ui/j_security_check"), 403);
        assertPage(given().redirects().follow(false).queryParam("token", "no-such-token").when().get("/ui/invitation"), 404)
                .body(not(containsString("ui-nav")));
    }

    @Test
    void aRefusedInviteKeepsWhatWasTypedAndNamesTheField() {
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/admin/users"))
                .formParam("email", "not-an-address")
                .formParam("role", "approver")
                .when().post("/ui/admin/users/invite")
                .then().statusCode(422)
                .body(containsString("value=\"not-an-address\""))
                .body(containsString("aria-invalid=\"true\""))
                .body(containsString("autofocus"))
                .body(containsString("Enter an e-mail address."))
                .body(matchesPattern("(?s).*value=\"approver\" selected.*"));
    }

    @Test
    void aRefusedKitPreviewNamesTheStartDate() {
        String session = login();

        given().cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", WebStepUpSupport.csrfFrom(session, "/ui/import"))
                .formParam("path", "no-such-kit")
                .formParam("startDate", "")
                .formParam("importAi", "true")
                .when().post("/ui/import/preview")
                .then().statusCode(422)
                .body(containsString("Enter the series start date."))
                .body(containsString("value=\"true\" checked"));
    }

    @Test
    void aRefusedInvitationKeepsTheNamesAndNeverThePassword() {
        TestUsers.Invitation invitation = TestUsers.invite("form-" + UUID.randomUUID() + "@example.org", "reader");
        String password = "made-up-passphrase-for-a-refused-form";

        String html = TestUsers.chooseAccount(invitation.token(), "ab", password).asString();

        assertTrue(html.contains("value=\"ab\""), html);
        assertTrue(html.contains("aria-invalid=\"true\""), html);
        assertTrue(html.contains("The user name must have"), html);
        assertFalse(html.contains(password), html);
    }

    private static ValidatableResponse assertPage(Response response, int status) {
        return response.then()
                .statusCode(status)
                .contentType(containsString("text/html"))
                .body(matchesPattern(ERROR_ID));
    }

    private static String login() {
        return given().redirects().follow(false)
                .formParam("j_username", SecurityTestResource.ADMIN_USERNAME)
                .formParam("j_password", SecurityTestResource.ADMIN_PASSWORD)
                .when().post("/ui/j_security_check")
                .then().statusCode(302)
                .extract().cookie(SESSION_COOKIE);
    }
}
