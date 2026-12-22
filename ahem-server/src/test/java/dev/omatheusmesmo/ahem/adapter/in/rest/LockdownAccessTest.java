package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static org.hamcrest.Matchers.equalTo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.response.Response;

/**
 * What a lock down refuses of the ways to gain access, and what it leaves open to take access away. Every test
 * ends with the lock down row back to "never locked down".
 */
@QuarkusTest
class LockdownAccessTest {

    private static final String LOCKED = "urn:ahem:problem:lockdown-active";

    @AfterEach
    void lift() throws SQLException {
        try (Connection database = database();
                PreparedStatement reset = database.prepareStatement("update lockdown set active = false,"
                        + " entered_at = null, entered_by = null, lifted_at = null, lifted_by = null")) {
            reset.executeUpdate();
        }
    }

    @Test
    void noApiKeyIsCreatedWhileLockedDownAndRevokingStillWorks() throws SQLException {
        String existing = ApiKeys.create("reader").path("id");
        enter();

        createKey().then().statusCode(409).body("type", equalTo(LOCKED));
        ApiKeys.asAdmin().when().delete("/api/v1/api-keys/" + existing).then().statusCode(204);

        lift();
        createKey().then().statusCode(201);
    }

    @Test
    void accessIsNotGivenBackWhileLockedDownButCanStillBeTakenAway() throws SQLException {
        UUID user = TestUsers.create("editor").id();
        enter();

        ceiling(user, "reader").then().statusCode(200);
        ceiling(user, "reader").then().statusCode(200);
        ceiling(user, "approver").then().statusCode(409).body("type", equalTo(LOCKED));
        ApiKeys.asAdmin().when().post("/api/v1/admin/users/" + user + "/disable").then().statusCode(200);
        enable(user).then().statusCode(409).body("type", equalTo(LOCKED));
        ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + user)
                .then().statusCode(200)
                .body("status", equalTo("DISABLED"))
                .body("roleCeiling", equalTo("reader"));
        ApiKeys.asAdmin().contentType("application/json")
                .body(Map.of("email", "locked-" + UUID.randomUUID() + "@example.org", "role", "reader"))
                .when().post("/api/v1/admin/invitations")
                .then().statusCode(409).body("type", equalTo(LOCKED));

        lift();
        enable(user).then().statusCode(200);
        ceiling(user, "approver").then().statusCode(200);
    }

    protected Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", OWNER_DB_USER);
        credentials.setProperty("password", OWNER_DB_PASSWORD);
        return new Driver().connect(ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class),
                credentials);
    }

    private static void enter() {
        ApiKeys.asAdmin().contentType("application/json").body(Map.of("revokeApiKeys", false))
                .when().post("/api/v1/admin/lockdown")
                .then().statusCode(200);
    }

    private static Response createKey() {
        return ApiKeys.asAdmin().contentType("application/json")
                .body(Map.of("name", "lockdown-" + UUID.randomUUID(), "roles", List.of("reader")))
                .when().post("/api/v1/api-keys");
    }

    private static Response ceiling(UUID user, String role) {
        return ApiKeys.asAdmin().contentType("application/json")
                .body(Map.of("role", role))
                .when().put("/api/v1/admin/users/" + user + "/role-ceiling");
    }

    private static Response enable(UUID user) {
        return ApiKeys.asAdmin().when().post("/api/v1/admin/users/" + user + "/enable");
    }
}
