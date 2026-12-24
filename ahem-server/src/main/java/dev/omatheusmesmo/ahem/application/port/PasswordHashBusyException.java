package dev.omatheusmesmo.ahem.application.port;

/**
 * Thrown by {@link PasswordHasher#verify} and {@link PasswordHasher#hash} when too much password hashing is
 * already queued. It is not a wrong password: the caller answers with a retry hint and does not count the
 * attempt against the account. A second factor is the exception: see {@code AppUserService}.
 */
public class PasswordHashBusyException extends RuntimeException {

    public PasswordHashBusyException() {
        super("Too many password checks are waiting");
    }
}
