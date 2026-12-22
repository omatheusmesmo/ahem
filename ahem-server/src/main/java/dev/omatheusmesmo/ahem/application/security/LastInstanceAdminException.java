package dev.omatheusmesmo.ahem.application.security;

/**
 * Refuses to disable the only person who can still administer the instance.
 */
public class LastInstanceAdminException extends RuntimeException {

    public LastInstanceAdminException() {
        super("This is the last active instance administrator. Without it nobody could manage users or the instance.");
    }
}
