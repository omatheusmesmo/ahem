package dev.omatheusmesmo.ahem.application.port;

import dev.omatheusmesmo.ahem.domain.Lockdown;

/**
 * Stores the one lock down row. It is read from the database every time, so a restart changes nothing.
 */
public interface LockdownRepository {

    Lockdown read();

    /**
     * Reads the row and keeps the switch from changing until the transaction ends. Everything that must not happen
     * after a lock down is entered reads it this way. Needs a transaction.
     */
    Lockdown readShared();

    /**
     * Reads the row to change it, after waiting for every transaction that holds a shared read. Needs a transaction.
     */
    Lockdown readForUpdate();

    void save(Lockdown lockdown);
}
