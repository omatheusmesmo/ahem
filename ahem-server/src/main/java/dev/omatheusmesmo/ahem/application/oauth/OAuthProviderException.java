package dev.omatheusmesmo.ahem.application.oauth;

/**
 * Thrown when a social network provider fails or returns an unexpected response during token
 * exchange or identity lookup.
 */
public class OAuthProviderException extends RuntimeException {

    public OAuthProviderException(String message) {
        super(message);
    }

    public OAuthProviderException(String message, Throwable cause) {
        super(message, cause);
    }
}
