package dev.omatheusmesmo.ahem.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.eclipse.microprofile.config.ConfigProvider;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.omatheusmesmo.ahem.support.TenantRows;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Upgrades an installation whose single role owns the tables and is not a superuser, the one case where forced
 * row level security applies to migrations too.
 */
@QuarkusTest
class RowSecurityMigrationTest {

    private static final String ROLE_PASSWORD = "test-only-single-role-password";

    private final String name = "single_" + UUID.randomUUID().toString().replace("-", "");

    @TempDir
    Path laterMigrations;

    @BeforeEach
    void createTheRoleAndItsSchema() throws SQLException {
        TenantRows.execute("create role " + name + " login password '" + ROLE_PASSWORD
                + "' nosuperuser nobypassrls", "create schema " + name + " authorization " + name);
    }

    @AfterEach
    void dropThem() throws SQLException {
        TenantRows.execute("drop schema " + name + " cascade", "drop role " + name);
    }

    @Test
    void anUpgradedInstallationKeepsItsDataAndLaterMigrationsSeeIt() throws IOException, SQLException {
        flyway(MigrationVersion.fromVersion("14"), "filesystem:src/main/resources/db/migration").migrate();
        UUID user = UUID.randomUUID();
        execute("""
                insert into app_user (id, username, password_hash, instance_role, role_ceiling, status, created_at,
                    updated_at) values ('%s', 'single', '!', 'INSTANCE_ADMIN', 'APPROVER', 'ACTIVE', now(), now())
                """.formatted(user));
        execute("insert into series (id, owner_user_id, slug, title) values (gen_random_uuid(), '" + user
                + "', 'kept', 'Kept')");
        execute("insert into audit_event (id, at, actor, actor_type, action, outcome) values (gen_random_uuid(),"
                + " now() - interval '400 days', 'single', 'test', 'TEST_SEED', 'SUCCESS')");
        Files.writeString(laterMigrations.resolve("V999__probe.sql"), "update series set title = 'touched';");

        flyway(MigrationVersion.LATEST, "filesystem:src/main/resources/db/migration",
                "filesystem:" + laterMigrations).migrate();

        assertEquals(List.of(), query("select title from series"));
        assertEquals(List.of("touched"), query("set ahem.across_owners = 'on'", "select title from series"));
        assertEquals(List.of("1"), query("select purge_audit_events(now() - interval '100 days', 10)"));
    }

    private Flyway flyway(MigrationVersion target, String... locations) {
        return Flyway.configure()
                .dataSource(url(), name, ROLE_PASSWORD)
                .schemas(name)
                .defaultSchema(name)
                .createSchemas(false)
                .locations(locations)
                .target(target)
                .load();
    }

    private void execute(String sql) throws SQLException {
        try (Connection database = connect(); Statement statement = database.createStatement()) {
            statement.execute(sql);
        }
    }

    private List<String> query(String... statements) throws SQLException {
        try (Connection database = connect(); Statement statement = database.createStatement()) {
            for (int index = 0; index < statements.length - 1; index++) {
                statement.execute(statements[index]);
            }
            try (ResultSet rows = statement.executeQuery(statements[statements.length - 1])) {
                List<String> values = new ArrayList<>();
                while (rows.next()) {
                    values.add(rows.getString(1));
                }
                return values;
            }
        }
    }

    private Connection connect() throws SQLException {
        Connection connection = DriverManager.getConnection(url(), name, ROLE_PASSWORD);
        connection.setSchema(name);
        return connection;
    }

    private static String url() {
        return ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class);
    }
}
