package dev.omatheusmesmo.ahem.application.security;

/** The state of the user does not allow what was asked. */
public class UserDeletionRefusedException extends RuntimeException {

    public UserDeletionRefusedException(String message) {
        super(message);
    }
}
