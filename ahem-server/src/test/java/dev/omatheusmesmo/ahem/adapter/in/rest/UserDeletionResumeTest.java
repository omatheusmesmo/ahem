package dev.omatheusmesmo.ahem.adapter.in.rest;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static org.hamcrest.Matchers.equalTo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Properties;
import java.util.UUID;

import jakarta.inject.Inject;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import dev.omatheusmesmo.ahem.application.security.UserDeletionService;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.TestUsers;
import dev.omatheusmesmo.ahem.support.TestUsers.TestUser;
import io.quarkus.test.junit.QuarkusTest;

/** The retry job is not reachable over HTTP, so this has no packaged variant. */
@QuarkusTest
class UserDeletionResumeTest {

    @Inject
    UserDeletionService deletions;

    @Test
    void aDeletionWaitingForAKeyDoesNotHoldBackTheOthers() throws SQLException {
        TestUser stuck = TestUsers.create("approver");
        TestUser other = TestUsers.create("approver");
        UUID account = UUID.randomUUID();
        execute("insert into social_account (id, network, external_id, handle, status, created_at, updated_at,"
                + " owner_user_id) values (?, 'X', ?, '@made-up', 'ACTIVE', now(), now(), ?)",
                account, "ext-" + account, stuck.id());
        execute("insert into credential (id, account_id, owner_user_id, aad_version, kind, provider, ciphertext,"
                + " nonce, key_version, created_at, updated_at) values (?, ?, ?, 2, 'ACCESS_TOKEN', 'config',"
                + " decode('00', 'hex'), decode('00', 'hex'), 999, now(), now())",
                UUID.randomUUID(), account, stuck.id());
        execute("update app_user set status = 'DELETING', disabled_at = now() where id in (?, ?)",
                stuck.id(), other.id());

        deletions.resumeAll();

        ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + other.id()).then().statusCode(404);
        ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + stuck.id()).then().statusCode(200)
                .body("status", equalTo("DELETING"));
        execute("delete from credential where account_id = ?", account);
        deletions.resumeAll();
        ApiKeys.asAdmin().when().get("/api/v1/admin/users/" + stuck.id()).then().statusCode(404);
    }

    private static void execute(String sql, Object... parameters) throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", OWNER_DB_USER);
        credentials.setProperty("password", OWNER_DB_PASSWORD);
        String url = ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class);
        try (Connection db = new Driver().connect(url, credentials);
                PreparedStatement statement = db.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setObject(i + 1, parameters[i]);
            }
            statement.executeUpdate();
        }
    }
}
