package dev.omatheusmesmo.ahem.application.limits;

import dev.omatheusmesmo.ahem.domain.DomainException;

/** A per user limit refused new work. The status is the one the HTTP API answers. */
public class LimitExceededException extends DomainException {

    public static final int CONFLICT = 409;
    public static final int CONTENT_TOO_LARGE = 413;

    private final int status;

    public LimitExceededException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
