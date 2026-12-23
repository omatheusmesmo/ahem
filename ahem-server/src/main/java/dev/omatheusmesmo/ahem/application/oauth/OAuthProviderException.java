package dev.omatheusmesmo.ahem.application.oauth;

/**
 * Thrown when a social network provider fails or returns an unexpected response during token
 * exchange or identity lookup.
 */
public class OAuthProviderException extends RuntimeException {

    private final ConnectionFailure failure;

    public OAuthProviderException(String message) {
        this(message, ConnectionFailure.UNKNOWN);
    }

    public OAuthProviderException(String message, ConnectionFailure failure) {
        super(message);
        this.failure = failure;
    }

    public OAuthProviderException(String message, Throwable cause) {
        this(message, cause, ConnectionFailure.UNKNOWN);
    }

    public OAuthProviderException(String message, Throwable cause, ConnectionFailure failure) {
        super(message, cause);
        this.failure = failure;
    }

    public ConnectionFailure failure() {
        return failure;
    }
}
