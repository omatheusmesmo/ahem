package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Status;
import jakarta.transaction.TransactionSynchronizationRegistry;

import dev.omatheusmesmo.ahem.application.port.TenantSession;

@ApplicationScoped
class RowSecurityTenantSession implements TenantSession {

    private final TransactionSynchronizationRegistry transaction;

    private final EntityManager entityManager;

    private final DataSource dataSource;

    private final RowSecuritySettings settings;

    RowSecurityTenantSession(TransactionSynchronizationRegistry transaction, EntityManager entityManager,
            DataSource dataSource, RowSecuritySettings settings) {
        this.transaction = transaction;
        this.entityManager = entityManager;
        this.dataSource = dataSource;
        this.settings = settings;
    }

    @Override
    public void flush() {
        if (transaction.getTransactionStatus() == Status.STATUS_ACTIVE) {
            entityManager.flush();
        }
    }

    @Override
    public void apply() {
        int status = transaction.getTransactionStatus();
        if (status != Status.STATUS_ACTIVE && status != Status.STATUS_MARKED_ROLLBACK) {
            return;
        }
        try (Connection connection = dataSource.getConnection()) {
            settings.write(connection);
        } catch (SQLException failure) {
            throw new IllegalStateException("The row level security settings could not be written", failure);
        }
    }

    @Override
    public void abandon() {
        if (transaction.getTransactionStatus() == Status.STATUS_ACTIVE) {
            transaction.setRollbackOnly();
        }
    }
}
