package dev.omatheusmesmo.ahem.adapter.in.web;

import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.SESSION_COOKIE;
import static dev.omatheusmesmo.ahem.adapter.in.web.WebStepUpSupport.csrfFrom;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import io.quarkus.test.common.DevServicesContext;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;

/**
 * The packaged application cannot be restarted from a test. What a restart needs is that the state lives in the
 * database and is read on every decision: one test writes the row behind the application's back and sees it take
 * effect, the other enters through the application and finds the row written.
 */
@QuarkusIntegrationTest
@QuarkusTestResource(OAuthTestResource.class)
@TestProfile(WebStepUpIntegrationTestProfile.class)
class LockdownIT {

    private static final String PAGE = "/ui/security/lockdown";

    DevServicesContext devServices;

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    private WebStepUpSupport.Enrolment enrolment;

    @BeforeEach
    void enrolAdminOnce() {
        enrolment = WebStepUpSupport.enrolOnce();
    }

    @AfterEach
    void restore() throws SQLException {
        execute("update lockdown set active = false, entered_at = null, entered_by = null, lifted_at = null,"
                + " lifted_by = null");
    }

    @Test
    void theStateIsReadFromTheDatabaseSoARestartKeepsIt() throws SQLException {
        execute("update lockdown set active = true, entered_at = now(), entered_by = 'written-by-sql'");

        ApiKeys.asAdmin()
                .when().get("/api/v1/admin/lockdown")
                .then().statusCode(200)
                .body("active", equalTo(true))
                .body("enteredBy", equalTo("written-by-sql"));
        ApiKeys.asAdmin()
                .when().post("/api/v1/publications/" + UUID.randomUUID() + "/publish-now?version=0")
                .then().statusCode(409)
                .body("type", equalTo("urn:ahem:problem:lockdown-active"));
        given().when().get(readiness).then().statusCode(200).body("status", equalTo("UP"));
    }

    @Test
    void enteringAndLiftingThroughThePackagedApplication() throws SQLException {
        String before = WebStepUpSupport.loginWithRecoveryCode(enrolment);

        ApiKeys.asAdmin()
                .contentType("application/json")
                .body(Map.of("revokeApiKeys", false))
                .when().post("/api/v1/admin/lockdown")
                .then().statusCode(200)
                .body("active", equalTo(true));

        assertTrue(storedActive());
        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, before)
                .when().get("/ui/dashboard")
                .then().statusCode(302);

        String session = WebStepUpSupport.loginWithRecoveryCode(enrolment);
        String csrf = csrfFrom(session, PAGE);
        given().cookie(SESSION_COOKIE, session)
                .when().get(PAGE)
                .then().statusCode(200)
                .body(containsString("Lock down is on"));
        given().redirects().follow(false)
                .cookie(SESSION_COOKIE, session)
                .formParam("csrf-token", csrf)
                .when().post(PAGE + "/leave")
                .then().statusCode(200);

        assertEquals(false, storedActive());
    }

    @Test
    void enteringRevokesPendingInvitations() throws SQLException {
        UUID invitation = UUID.randomUUID();
        execute("insert into user_invitation (id, email, role_ceiling, token_hash, created_by, created_at, expires_at)"
                + " select '" + invitation + "', 'pending-" + invitation + "@example.org', 'READER', '"
                + invitation.toString().replace("-", "") + "', id, now(), now() + interval '1 day' from app_user"
                + " where instance_role = 'INSTANCE_ADMIN' limit 1");

        ApiKeys.asAdmin()
                .contentType("application/json")
                .body(Map.of("revokeApiKeys", false))
                .when().post("/api/v1/admin/lockdown")
                .then().statusCode(200);

        try (Connection db = database();
                PreparedStatement query = db.prepareStatement(
                        "select revoked_at is not null from user_invitation where id = ?")) {
            query.setObject(1, invitation);
            try (ResultSet rows = query.executeQuery()) {
                assertTrue(rows.next());
                assertTrue(rows.getBoolean(1));
            }
        }
    }

    private boolean storedActive() throws SQLException {
        try (Connection db = database();
                PreparedStatement query = db.prepareStatement("select active from lockdown where id = 1");
                ResultSet rows = query.executeQuery()) {
            assertTrue(rows.next());
            return rows.getBoolean(1);
        }
    }

    private void execute(String sql) throws SQLException {
        try (Connection db = database(); PreparedStatement statement = db.prepareStatement(sql)) {
            statement.executeUpdate();
        }
    }

    private Connection database() throws SQLException {
        Map<String, String> props = devServices.devServicesProperties();
        Properties credentials = new Properties();
        credentials.setProperty("user", SecurityTestResource.OWNER_DB_USER);
        credentials.setProperty("password", SecurityTestResource.OWNER_DB_PASSWORD);
        return new Driver().connect(props.get("quarkus.datasource.jdbc.url"), credentials);
    }
}
