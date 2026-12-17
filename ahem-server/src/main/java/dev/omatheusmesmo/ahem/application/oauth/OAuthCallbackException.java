package dev.omatheusmesmo.ahem.application.oauth;

/**
 * Thrown when an OAuth callback has a missing, unknown, reused, or expired state, or reports an
 * authorization denial from the provider.
 */
public class OAuthCallbackException extends RuntimeException {

    public OAuthCallbackException(String message) {
        super(message);
    }
}
