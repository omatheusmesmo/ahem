package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;

import io.quarkus.runtime.StartupEvent;

/**
 * PostgreSQL never applies row level security to a superuser or a role with {@code BYPASSRLS}. The server still
 * works as such a role, so it only says that the second isolation layer is off.
 */
@ApplicationScoped
class RowSecurityGuard {

    private static final Logger LOG = Logger.getLogger(RowSecurityGuard.class);

    private static final String BYPASSES = "select rolsuper or rolbypassrls from pg_roles where rolname = current_user";

    private final DataSource dataSource;

    RowSecurityGuard(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    void onStart(@Observes StartupEvent started) {
        if (bypasses()) {
            LOG.warn("Row level security is not in effect: the server connects to the database as a superuser or"
                    + " with BYPASSRLS. Give it a runtime role of its own, see the database roles page of the"
                    + " documentation.");
        }
    }

    private boolean bypasses() {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(BYPASSES)) {
            return rows.next() && rows.getBoolean(1);
        } catch (SQLException failure) {
            throw new IllegalStateException("The database role could not be checked", failure);
        }
    }
}
