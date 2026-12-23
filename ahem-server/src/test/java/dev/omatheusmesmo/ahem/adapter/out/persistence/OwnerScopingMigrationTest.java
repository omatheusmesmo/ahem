package dev.omatheusmesmo.ahem.adapter.out.persistence;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
 * Applies the owner scoping migration to a schema of its own that already holds content.
 */
@QuarkusTest
class OwnerScopingMigrationTest {

    private final UUID admin = UUID.randomUUID();
    private final UUID invited = UUID.randomUUID();

    private String schema;

    @BeforeEach
    void migrateToTheVersionBeforeOwners() {
        schema = "migration_" + UUID.randomUUID().toString().replace("-", "");
        flyway(MigrationVersion.fromVersion("7")).migrate();
    }

    @AfterEach
    void dropTheSchema() throws SQLException {
        execute("drop schema " + schema + " cascade");
    }

    @Test
    void allExistingContentGoesToTheBootstrapAdministrator() throws SQLException {
        insertUser(admin, "owner", "INSTANCE_ADMIN", "now() - interval '1 day'");
        insertUser(invited, "guest", "USER", "now()");
        insertContent();

        flyway(MigrationVersion.LATEST).migrate();

        for (String table : List.of("series", "publication", "media_asset", "manual_task", "metric_snapshot",
                "social_account", "credential", "oauth_pending")) {
            assertEquals(List.of(admin.toString()), query("select distinct owner_user_id::text from " + table), table);
        }
    }

    @Test
    void contentWithoutAnyUserGetsAnAdministratorWithoutAPassword() throws SQLException {
        insertContent();

        flyway(MigrationVersion.LATEST).migrate();

        assertEquals(List.of("!/INSTANCE_ADMIN"),
                query("select password_hash || '/' || instance_role from app_user"));
        assertEquals(query("select id::text from app_user"), query("select owner_user_id::text from publication"));
    }

    @Test
    void slugsAndContentAreUniquePerOwnerOnly() throws SQLException {
        insertUser(admin, "owner", "INSTANCE_ADMIN", "now()");
        insertUser(invited, "guest", "USER", "now()");
        insertContent();
        flyway(MigrationVersion.LATEST).migrate();

        execute("insert into series (id, slug, title, owner_user_id) values ('" + UUID.randomUUID()
                + "', 'shared', 'Other', '" + invited + "')");
        insertAsset(invited);

        assertThrows(SQLException.class, () -> execute("insert into series (id, slug, title, owner_user_id) values ('"
                + UUID.randomUUID() + "', 'shared', 'Again', '" + admin + "')"));
        assertThrows(SQLException.class, () -> insertAsset(admin));
    }

    @Test
    void aTaskCannotBelongToAnotherOwnerThanItsPublication() throws SQLException {
        insertUser(admin, "owner", "INSTANCE_ADMIN", "now()");
        insertUser(invited, "guest", "USER", "now()");
        insertContent();
        flyway(MigrationVersion.LATEST).migrate();

        assertThrows(SQLException.class,
                () -> execute("update manual_task set owner_user_id = '" + invited + "'"));
        assertThrows(SQLException.class,
                () -> execute("update metric_snapshot set owner_user_id = '" + invited + "'"));
    }

    @Test
    void oldCredentialsKeepTheirBindingAndTwoUsersMayConnectTheSameAccount() throws SQLException {
        insertUser(admin, "owner", "INSTANCE_ADMIN", "now()");
        insertUser(invited, "guest", "USER", "now()");
        insertContent();
        flyway(MigrationVersion.LATEST).migrate();

        assertEquals(List.of("1"), query("select aad_version::text from credential"));
        insertAccountOf(invited);
        assertThrows(SQLException.class, () -> insertAccountOf(invited));
        assertThrows(SQLException.class,
                () -> execute("update credential set owner_user_id = '" + invited + "'"));
    }

    @Test
    void accountsWithoutAnyUserGetAnAdministratorWithoutAPassword() throws SQLException {
        execute("insert into social_account (id, network, external_id, handle, status, created_at, updated_at)"
                + " values ('" + UUID.randomUUID() + "', 'X', 'ext', '@ext', 'ACTIVE', now(), now())");

        flyway(MigrationVersion.LATEST).migrate();

        assertEquals(query("select id::text from app_user"), query("select owner_user_id::text from social_account"));
    }

    private void insertAccountOf(UUID owner) throws SQLException {
        execute("insert into social_account (id, owner_user_id, network, external_id, handle, status, created_at,"
                + " updated_at) values ('" + UUID.randomUUID() + "', '" + owner
                + "', 'X', 'ext', '@ext', 'ACTIVE', now(), now())");
    }

    @Test
    void anEmptyDatabaseStaysEmpty() throws SQLException {
        flyway(MigrationVersion.LATEST).migrate();

        assertEquals(List.of("0"), query("select count(*)::text from app_user"));
    }

    private void insertUser(UUID id, String name, String instanceRole, String createdAt) throws SQLException {
        execute("insert into app_user (id, username, password_hash, created_at, updated_at, instance_role,"
                + " role_ceiling, status) values ('" + id + "', '" + name + "', 'hash', " + createdAt + ", now(), '"
                + instanceRole + "', 'APPROVER', 'ACTIVE')");
    }

    private void insertContent() throws SQLException {
        UUID account = UUID.randomUUID();
        UUID series = UUID.randomUUID();
        UUID post = UUID.randomUUID();
        UUID publication = UUID.randomUUID();
        execute("insert into social_account (id, network, external_id, handle, status, created_at, updated_at)"
                + " values ('" + account + "', 'X', 'ext', '@ext', 'ACTIVE', now(), now())");
        execute("insert into credential (id, account_id, kind, ciphertext, nonce, key_version, created_at,"
                + " updated_at) values ('" + UUID.randomUUID() + "', '" + account
                + "', 'ACCESS_TOKEN', '\\x00', '\\x00', 1, now(), now())");
        execute("insert into oauth_pending (state, network, pkce_verifier, redirect_uri, created_at, expires_at)"
                + " values ('" + UUID.randomUUID() + "', 'X', 'verifier', 'http://127.0.0.1/callback', now(), now())");
        execute("insert into series (id, slug, title) values ('" + series + "', 'shared', 'Series')");
        execute("insert into post (id, series_id, ordinal, slug, title) values ('" + post + "', '" + series
                + "', 1, 'post', 'Post')");
        execute("insert into publication (id, post_id, account_id, network, format, status, version, created_at,"
                + " updated_at) values ('" + publication + "', '" + post + "', '" + account
                + "', 'X', 'X_THREAD', 'PUBLISHED', 0, now(), now())");
        insertAsset(null);
        execute("insert into manual_task (id, publication_id, kind, title, instructions, status, created_at)"
                + " values ('" + UUID.randomUUID() + "', '" + publication + "', 'KIND', 'Task', 'Do it', 'OPEN',"
                + " now())");
        execute("insert into metric_snapshot (id, publication_id, captured_at, source) values ('" + UUID.randomUUID()
                + "', '" + publication + "', now(), 'MANUAL')");
    }

    private void insertAsset(UUID owner) throws SQLException {
        execute("insert into media_asset (id, sha256, original_filename, content_type, size_bytes, storage_path,"
                + " created_at" + (owner == null ? "" : ", owner_user_id, last_uploaded_at") + ") values ('"
                + UUID.randomUUID() + "', '" + "ab".repeat(32) + "', 'a.png', 'image/png', 1, 'ab/ab/a', now()"
                + (owner == null ? "" : ", '" + owner + "', now()") + ")");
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
