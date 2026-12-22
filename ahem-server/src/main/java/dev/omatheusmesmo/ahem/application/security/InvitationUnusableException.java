package dev.omatheusmesmo.ahem.application.security;

/**
 * The invitation is unknown, used, revoked or expired. It does not say which.
 */
public class InvitationUnusableException extends RuntimeException {

    public InvitationUnusableException() {
        super("This invitation link cannot be used");
    }
}
