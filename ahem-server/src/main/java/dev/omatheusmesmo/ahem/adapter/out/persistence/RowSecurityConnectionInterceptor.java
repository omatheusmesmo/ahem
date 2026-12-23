package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.sql.Connection;
import java.sql.SQLException;

import jakarta.enterprise.context.ApplicationScoped;

import io.agroal.api.AgroalPoolInterceptor;

/**
 * Agroal calls this when a transaction takes its connection, after enlisting it, so auto commit is already off
 * and the settings end with the transaction. A connection taken outside a transaction gets none and therefore
 * sees no user owned row.
 */
@ApplicationScoped
class RowSecurityConnectionInterceptor implements AgroalPoolInterceptor {

    private final RowSecuritySettings settings;

    RowSecurityConnectionInterceptor(RowSecuritySettings settings) {
        this.settings = settings;
    }

    @Override
    public void onConnectionAcquire(Connection connection) {
        try {
            if (!connection.getAutoCommit()) {
                settings.write(connection);
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("The row level security settings could not be written", failure);
        }
    }
}
