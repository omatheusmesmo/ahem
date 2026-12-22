package dev.omatheusmesmo.ahem.support;

import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_PASSWORD;
import static dev.omatheusmesmo.ahem.support.SecurityTestResource.OWNER_DB_USER;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.eclipse.microprofile.config.ConfigProvider;

/**
 * Removes audit events that a test must not leave behind, as the owner role. The runtime role that the server and the
 * injected {@code EntityManager} use cannot: for it the audit log is append-only.
 */
public final class AuditLogCleanup {

    private AuditLogCleanup() {
    }

    public static void deleteEventsAfter(Instant limit) {
        delete("delete from audit_event where at > ?", OffsetDateTime.ofInstant(limit, ZoneOffset.UTC));
    }

    public static void deleteSignInsOf(String actor) {
        delete("delete from audit_event where action = 'LOGIN_SUCCESS' and actor = ?", actor);
    }

    private static void delete(String sql, Object parameter) {
        String url = ConfigProvider.getConfig().getValue("quarkus.datasource.jdbc.url", String.class);
        try (Connection database = DriverManager.getConnection(url, OWNER_DB_USER, OWNER_DB_PASSWORD);
                PreparedStatement statement = database.prepareStatement(sql)) {
            statement.setObject(1, parameter);
            statement.executeUpdate();
        } catch (SQLException failure) {
            throw new IllegalStateException("Failed to clean up the audit log", failure);
        }
    }
}
