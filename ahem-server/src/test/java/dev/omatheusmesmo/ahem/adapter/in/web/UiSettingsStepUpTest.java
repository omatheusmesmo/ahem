package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.support.TestUsers.SESSION_COOKIE;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(UiSettingsStepUpTestProfile.class)
class UiSettingsStepUpTest {

    @Test
    void everyChangeAsksForTheSecondFactorAgainOnceItIsStale() {
        String session = TestUsers.create("approver").signIn();
        String csrf = TestUsers.csrfOf(session, "/ui/settings");
        String id = UUID.randomUUID().toString();

        WebStepUpSupport.waitPastStepUpWindow();

        for (String path : List.of("/ui/settings/budget", "/ui/settings/webhook", "/ui/settings/webhook/remove",
                "/ui/settings/password", "/ui/access/keys/create", "/ui/access/keys/revoke",
                "/ui/access/grants/revoke", "/ui/accounts/app", "/ui/accounts/app/delete")) {
            String location = given().redirects().follow(false)
                    .cookie(SESSION_COOKIE, session)
                    .contentType("application/x-www-form-urlencoded")
                    .formParams(Map.of("csrf-token", csrf, "id", id, "budget", "3", "name", "stale", "role",
                            "reader", "network", "X"))
                    .when().post(path)
                    .then().statusCode(303)
                    .extract().header("Location");
            assertTrue(location.contains("/ui/security/step-up"), path + " " + location);
        }
        given().cookie(SESSION_COOKIE, session).when().get("/ui/settings")
                .then().statusCode(200)
                .body(containsString("You have not set a budget."), containsString("Verify your second factor"));
    }
}
