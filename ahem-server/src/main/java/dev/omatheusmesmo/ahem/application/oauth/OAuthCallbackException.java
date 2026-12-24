package dev.omatheusmesmo.ahem.application.oauth;

/**
 * Thrown when an OAuth callback has a missing, unknown, reused, or expired state, reports an authorization denial
 * from the provider, or the provider refuses to identify the account that signed in.
 */
public class OAuthCallbackException extends RuntimeException {

    private final ConnectionFailure failure;

    public OAuthCallbackException(String message) {
        this(message, ConnectionFailure.UNKNOWN);
    }

    public OAuthCallbackException(String message, ConnectionFailure failure) {
        super(message);
        this.failure = failure;
    }

    public ConnectionFailure failure() {
        return failure;
    }
}
