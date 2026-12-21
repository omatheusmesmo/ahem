package dev.omatheusmesmo.ahem.application.security;

/**
 * Raised when a sensitive operation requires a fresh TOTP verification.
 */
public class StepUpRequiredException extends RuntimeException {

    public StepUpRequiredException(String message) {
        super(message);
    }
}
