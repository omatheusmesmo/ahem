package dev.omatheusmesmo.ahem.application.security;

import dev.omatheusmesmo.ahem.domain.DomainException;

/**
 * The request is refused because the instance is locked down.
 */
public class LockdownActiveException extends DomainException {

    public LockdownActiveException() {
        super("Ahem is locked down: publishing is paused. Lift the lock down from the web UI first.");
    }
}
