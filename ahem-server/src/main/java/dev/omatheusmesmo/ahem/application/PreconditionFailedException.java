package dev.omatheusmesmo.ahem.application;

/**
 * Thrown when a write request violates a precondition such as a missing or mismatched {@code If-Match}
 * version header.
 */
public class PreconditionFailedException extends RuntimeException {

    public PreconditionFailedException(String message) {
        super(message);
    }
}
