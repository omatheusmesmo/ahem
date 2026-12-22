package dev.omatheusmesmo.ahem.adapter.out.persistence;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import org.eclipse.microprofile.config.ConfigProvider;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.Driver;

import io.quarkus.test.junit.QuarkusTest;

/**
 * Applies the migration of users to a schema of its own that holds data from before it, because the shared
 * database is already migrated.
 */
@QuarkusTest
class MultiUserMigrationTest {

    private String schema;

    @BeforeEach
    void migrateToTheVersionBeforeUsers() {
        schema = "migration_" + UUID.randomUUID().toString().replace("-", "");
        flyway(MigrationVersion.fromVersion("5")).migrate();
    }

    @AfterEach
    void dropTheSchema() throws SQLException {
        execute("drop schema " + schema + " cascade");
    }

    @Test
    void theExistingAdministratorBecomesTheOwnerOfEverything() throws SQLException {
        UUID admin = UUID.randomUUID();
        execute("insert into app_user (id, username, password_hash, created_at, updated_at) values ('" + admin
                + "', 'matheus', 'hash', now(), now())");
        insertCredentials();
        execute("insert into audit_event (id, at, actor, actor_type, action, outcome) values ('" + UUID.randomUUID()
                + "', now(), 'matheus', 'web', 'LOGIN_SUCCESS', 'SUCCESS')");

        flyway(MigrationVersion.LATEST).migrate();

        assertEquals(List.of("INSTANCE_ADMIN/APPROVER/ACTIVE"),
                query("select instance_role || '/' || role_ceiling || '/' || status from app_user"));
        for (String table : List.of("api_key", "oauth_grant", "oauth_authorization_code")) {
            assertEquals(List.of(admin.toString()), query("select owner_user_id::text from " + table));
        }
        assertNull(query("select actor_user_id::text from audit_event").getFirst());
    }

    @Test
    void credentialsWithoutAnyUserGetAnAdministratorWithoutAPassword() throws SQLException {
        insertCredentials();

        flyway(MigrationVersion.LATEST).migrate();

        assertEquals(List.of("admin/!/INSTANCE_ADMIN"),
                query("select username || '/' || password_hash || '/' || instance_role from app_user"));
        assertEquals(query("select id::text from app_user"), query("select owner_user_id::text from api_key"));
    }

    @Test
    void anEmptyDatabaseStaysEmpty() throws SQLException {
        flyway(MigrationVersion.LATEST).migrate();

        assertEquals(List.of("0"), query("select count(*)::text from app_user"));
    }

    private void insertCredentials() throws SQLException {
        execute("insert into api_key (id, name, key_hash, prefix, roles, created_at) values ('" + UUID.randomUUID()
                + "', 'bootstrap', 'hash-of-a-key', 'ahm_abcd', 'ADMIN', now())");
        execute("insert into oauth_client (id, client_name, redirect_uris, token_endpoint_auth_method, created_at)"
                + " values ('client', 'cli', 'http://127.0.0.1/cb', 'none', now())");
        execute("insert into oauth_grant (id, client_id, client_name, role, created_at) values ('" + UUID.randomUUID()
                + "', 'client', 'cli', 'EDITOR', now())");
        execute("insert into oauth_authorization_code (id, code_hash, client_id, redirect_uri, code_challenge,"
                + " code_challenge_method, role, created_at, expires_at) values ('" + UUID.randomUUID()
                + "', 'hash-of-a-code', 'client', 'http://127.0.0.1/cb', 'challenge', 'S256', 'EDITOR', now(), now())");
    }

    private Flyway flyway(MigrationVersion target) {
        return Flyway.configure()
                .dataSource(config("quarkus.datasource.jdbc.url"), OWNER_DB_USER, OWNER_DB_PASSWORD)
                .schemas(schema)
                .defaultSchema(schema)
                .locations("filesystem:src/main/resources/db/migration")
                .target(target)
                .load();
    }

    private void execute(String sql) throws SQLException {
        try (Connection db = database(); Statement statement = db.createStatement()) {
            statement.execute(sql);
        }
    }

    private List<String> query(String sql) throws SQLException {
        try (Connection db = database();
                PreparedStatement statement = db.prepareStatement(sql);
                ResultSet rows = statement.executeQuery()) {
            List<String> values = new ArrayList<>();
            while (rows.next()) {
                values.add(rows.getString(1));
            }
            return values;
        }
    }

    private Connection database() throws SQLException {
        Properties credentials = new Properties();
        credentials.setProperty("user", OWNER_DB_USER);
        credentials.setProperty("password", OWNER_DB_PASSWORD);
        Connection connection = new Driver().connect(config("quarkus.datasource.jdbc.url"), credentials);
        connection.setSchema(schema);
        return connection;
    }

    private static String config(String key) {
        return ConfigProvider.getConfig().getValue(key, String.class);
    }
}
