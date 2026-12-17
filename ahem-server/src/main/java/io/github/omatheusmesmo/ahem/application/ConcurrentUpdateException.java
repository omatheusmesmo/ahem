package io.github.omatheusmesmo.ahem.application;

import java.util.UUID;

/**
 * Someone else changed the same record after it was read. The caller reads it again and retries.
 */
public class ConcurrentUpdateException extends RuntimeException {

    private final UUID id;

    public ConcurrentUpdateException(String what, UUID id) {
        super(what + " " + id + " was changed by someone else");
        this.id = id;
    }

    public UUID id() {
        return id;
    }
}
