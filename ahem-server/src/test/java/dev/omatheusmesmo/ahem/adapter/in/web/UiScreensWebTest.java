package dev.omatheusmesmo.ahem.adapter.in.web;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.ValidatableResponse;

/** Every screen renders in the shell and stays inside the content security policy, which allows no script or inline style. */
@QuarkusTest
class UiScreensWebTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "/ui/dashboard",
            "/ui/calendar",
            "/ui/posts/new",
            "/ui/publications",
            "/ui/tasks",
            "/ui/agenda",
            "/ui/metrics",
            "/ui/accounts",
            "/ui/access",
            "/ui/security",
            "/ui/security/totp",
            "/ui/security/step-up",
            "/ui/security/lockdown",
            "/ui/import",
            "/ui/audit",
            "/ui/admin/users",
            "/ui/admin/storage"
    })
    void aScreenRendersInTheShell(String path) {
        shell(given().cookie(WebSessionSupport.SESSION_COOKIE, WebSessionSupport.signIn("screens"))
                .urlEncodingEnabled(false)
                .when().get(path)
                .then());
    }

    @Test
    void anErrorPageKeepsTheShell() {
        inShell(given().cookie(WebSessionSupport.SESSION_COOKIE, WebSessionSupport.signIn("screens"))
                .queryParam("code", "not-found")
                .when().get("/ui/error")
                .then()
                .statusCode(404))
                .body(containsString("Page not found"));
    }

    @Test
    void disconnectingAnAccountAsksFirst() {
        shell(given().cookie(WebSessionSupport.SESSION_COOKIE, WebSessionSupport.signIn("screens"))
                .queryParam("id", UUID.randomUUID().toString())
                .when().get("/ui/accounts/disconnect-confirm")
                .then())
                .body(containsString("Disconnect account?"));
    }

    @Test
    void theBulkApprovalIsConfirmedOnAnHtmlPage() {
        String session = WebSessionSupport.signIn("screens");
        String token = given().cookie(WebSessionSupport.SESSION_COOKIE, session)
                .when().get("/ui/publications")
                .then().statusCode(200)
                .extract().htmlPath().getString("**.find { it.@name == 'csrf-token' }.@value");

        shell(given().cookie(WebSessionSupport.SESSION_COOKIE, session)
                .formParam("csrf-token", token)
                .formParam("id", UUID.randomUUID().toString())
                .when().post("/ui/publications/bulk-confirm")
                .then());
    }

    private static ValidatableResponse shell(ValidatableResponse response) {
        return inShell(response.statusCode(200));
    }

    private static ValidatableResponse inShell(ValidatableResponse response) {
        return response.contentType(containsString("text/html"))
                .body(containsString("aria-label=\"Main\""))
                .body(containsString("href=\"/ui/assets/ahem.css\""))
                .body(not(containsString("<script")))
                .body(not(containsString("<style")))
                .body(not(containsString("style=\"")));
    }
}
