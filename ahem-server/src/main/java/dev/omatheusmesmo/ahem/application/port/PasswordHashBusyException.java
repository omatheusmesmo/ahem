package dev.omatheusmesmo.ahem.application.port;

/**
 * Thrown by {@link PasswordHasher#verify} when too many password checks are already queued. It is not a
 * wrong password: the caller answers with a retry hint and does not count the attempt against the account.
 */
public class PasswordHashBusyException extends RuntimeException {

    public PasswordHashBusyException() {
        super("Too many password checks are waiting");
    }
}
