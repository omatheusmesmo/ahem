package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.ConnectGuidanceWebTest.administratorSession;
import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

/**
 * Uses its own database, so that no other test has connected an account to it. The database name is fixed at
 * build time, so there is no integration test subclass.
 */
@QuarkusTest
@TestProfile(DashboardNextStepWebTest.EmptyDatabaseProfile.class)
class DashboardNextStepWebTest {

    public static final class EmptyDatabaseProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("quarkus.datasource.devservices.db-name", "dashboard_next_step");
        }
    }

    @Test
    void theDashboardGivesOnlyGettingStartedWhileNoAccountIsConnected() {
        String administrator = dashboard(administratorSession());
        String editor = dashboard(TestUsers.create("editor").signIn());

        assertTrue(administrator.contains("Getting started"), administrator);
        assertTrue(administrator.contains("<a href=\"/ui/accounts\">Connect your first account</a>"), administrator);
        assertFalse(administrator.contains("Next step"), administrator);
        assertTrue(editor.contains("Connecting an account needs the approver role."), editor);
        assertFalse(editor.contains("Connect your first account"), editor);
        assertFalse(editor.contains("Next step"), editor);
        assertFalse(administrator.contains("All connected accounts look healthy."), administrator);
    }

    private static String dashboard(String session) {
        return given().cookie(TestUsers.SESSION_COOKIE, session)
                .when().get("/ui/dashboard")
                .then().statusCode(200).extract().asString();
    }
}
