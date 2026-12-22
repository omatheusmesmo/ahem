package dev.omatheusmesmo.ahem.application.port;

/**
 * Keeps the database connection of a running transaction in step with the tenant of the current work. Both
 * methods do nothing outside a transaction: a connection taken later reads the tenant on its own.
 */
public interface TenantSession {

    /** Sends pending changes to the database while the settings they were made under still apply. */
    void flush();

    /** Writes the settings of the current tenant into the transaction. */
    void apply();

    /** Makes the running transaction roll back. */
    void abandon();
}
