package dev.omatheusmesmo.ahem.adapter.out.persistence;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.RUNTIME_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.RUNTIME_DB_USER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class DatabasePrivilegesTest {

    private static final String DENIED = "42501";
    private static final String CHECK_VIOLATION = "23514";

    protected String jdbcUrl() {
        return ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class);
    }

    @Test
    void theRuntimeRoleCannotRunDdl() {
        assertDenied("create table privilege_probe (id integer)");
        assertDenied("create temporary table privilege_probe (id integer)");
        assertDenied("alter table post add column privilege_probe integer");
        assertDenied("drop table audit_event");
        assertDenied("create function privilege_probe() returns integer language sql as 'select 1'");
    }

    @Test
    void theRuntimeRoleCanOnlyAppendToAndReadTheAuditLog() throws SQLException {
        UUID id = insertAuditEvent(Instant.now());

        assertEquals(1, countAuditEvents(id));
        assertDenied("update audit_event set outcome = 'FAILURE' where id = '" + id + "'");
        assertDenied("delete from audit_event where id = '" + id + "'");
        assertDenied("truncate audit_event");
        assertEquals(1, countAuditEvents(id));
    }

    @Test
    void theRuntimeRoleCannotReadTheMigrationHistory() {
        assertDenied("select * from flyway_schema_history");
    }

    @Test
    void thePurgeFunctionRemovesOnlyOldEventsInBoundedBatches() throws SQLException {
        Instant ancient = Instant.now().minus(3650, ChronoUnit.DAYS);
        UUID old = insertAuditEvent(ancient);
        UUID recent = insertAuditEvent(Instant.now().minus(28, ChronoUnit.DAYS));

        purge(ancient.plusSeconds(1), 5000);

        assertEquals(0, countAuditEvents(old));
        assertEquals(1, countAuditEvents(recent));
        assertRefused(Instant.now().minus(28, ChronoUnit.DAYS), 100);
        assertRefused(Instant.now(), 100);
        assertRefused(ancient, 0);
        assertRefused(ancient, 5001);
        assertEquals(1, countAuditEvents(recent));
    }

    @Test
    void aTableCreatedByALaterMigrationIsWritableByTheRuntimeRole() throws SQLException {
        String table = "privilege_probe_" + UUID.randomUUID().toString().replace("-", "");
        try {
            execute(OWNER_DB_USER, OWNER_DB_PASSWORD, "create table " + table + " (id integer)");

            execute(RUNTIME_DB_USER, RUNTIME_DB_PASSWORD, "insert into " + table + " values (1)");
            assertEquals(1, readNumber("select id from " + table));
            execute(RUNTIME_DB_USER, RUNTIME_DB_PASSWORD, "update " + table + " set id = 2");
            assertEquals(2, readNumber("select id from " + table));
            execute(RUNTIME_DB_USER, RUNTIME_DB_PASSWORD, "delete from " + table);
            assertEquals(0, readNumber("select count(*) from " + table));
        } finally {
            execute(OWNER_DB_USER, OWNER_DB_PASSWORD, "drop table if exists " + table);
        }
    }

    private void assertDenied(String sql) {
        SQLException refused = assertThrows(SQLException.class,
                () -> execute(RUNTIME_DB_USER, RUNTIME_DB_PASSWORD, sql), sql);
        assertEquals(DENIED, refused.getSQLState(), sql);
    }

    private void assertRefused(Instant cutoff, int limit) {
        SQLException refused = assertThrows(SQLException.class, () -> purge(cutoff, limit));
        assertEquals(CHECK_VIOLATION, refused.getSQLState());
    }

    private Connection connect(String user, String password) throws SQLException {
        return DriverManager.getConnection(jdbcUrl(), user, password);
    }

    private void execute(String user, String password, String sql) throws SQLException {
        try (Connection database = connect(user, password); Statement statement = database.createStatement()) {
            statement.execute(sql);
        }
    }

    private int readNumber(String query) throws SQLException {
        try (Connection database = connect(RUNTIME_DB_USER, RUNTIME_DB_PASSWORD);
                Statement statement = database.createStatement();
                ResultSet rows = statement.executeQuery(query)) {
            rows.next();
            return rows.getInt(1);
        }
    }

    private void purge(Instant cutoff, int limit) throws SQLException {
        try (Connection database = connect(RUNTIME_DB_USER, RUNTIME_DB_PASSWORD);
                PreparedStatement statement = database.prepareStatement("select purge_audit_events(?, ?)")) {
            statement.setObject(1, OffsetDateTime.ofInstant(cutoff, ZoneOffset.UTC));
            statement.setInt(2, limit);
            statement.executeQuery().close();
        }
    }

    private UUID insertAuditEvent(Instant at) throws SQLException {
        UUID id = UUID.randomUUID();
        try (Connection database = connect(RUNTIME_DB_USER, RUNTIME_DB_PASSWORD);
                PreparedStatement statement = database.prepareStatement(
                        "insert into audit_event (id, at, actor, actor_type, action, outcome)"
                                + " values (?, ?, 'test', 'test', 'TEST_SEED', 'SUCCESS')")) {
            statement.setObject(1, id);
            statement.setObject(2, OffsetDateTime.ofInstant(at, ZoneOffset.UTC));
            statement.executeUpdate();
        }
        return id;
    }

    private int countAuditEvents(UUID id) throws SQLException {
        try (Connection database = connect(RUNTIME_DB_USER, RUNTIME_DB_PASSWORD);
                PreparedStatement statement = database.prepareStatement(
                        "select count(*) from audit_event where id = ?")) {
            statement.setObject(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }
}
