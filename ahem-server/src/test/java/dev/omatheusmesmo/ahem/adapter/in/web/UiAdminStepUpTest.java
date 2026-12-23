package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.SESSION_COOKIE;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(UiAdminStepUpTestProfile.class)
class UiAdminStepUpTest {

    private static final Pattern USER_LINK = Pattern.compile("href=\"(/ui/admin/users/[0-9a-f-]{36})\"");

    @Test
    void limitsAndRoleAskForTheSecondFactorAgainOnceItIsStale() {
        String session = WebStepUpSupport.loginWithRecoveryCode(WebStepUpSupport.enrolOnce());
        String users = given().cookie(SESSION_COOKIE, session).when().get("/ui/admin/users")
                .then().statusCode(200)
                .extract().asString();
        String admin = WebStepUpSupport.extractSingle(USER_LINK, users);
        String csrf = WebStepUpSupport.csrfFrom(session, admin);

        WebStepUpSupport.waitPastStepUpWindow();

        for (String path : new String[] { admin + "/limits", "/ui/admin/users/" + UUID.randomUUID() + "/role" }) {
            String location = given().redirects().follow(false)
                    .cookie(SESSION_COOKIE, session)
                    .contentType("application/x-www-form-urlencoded")
                    .formParams(Map.of("csrf-token", csrf, "accounts", "1", "role", "reader"))
                    .when().post(path)
                    .then().statusCode(303)
                    .extract().header("Location");
            assertTrue(location.contains("/ui/security/step-up"), path + " " + location);
        }
        given().cookie(SESSION_COOKIE, session).when().get(admin)
                .then().statusCode(200)
                .body(containsString("name=\"accounts\" min=\"0\" value=\"\""),
                        containsString("Verify your second factor"));
    }
}
