package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Duration;

/**
 * A token refresh did not complete for a reason that may pass, so the account keeps its status. The
 * message never carries the text of the underlying failure, which can name a URL that holds a token.
 */
public class TokenRefreshDeferredException extends OAuthProviderException {

    private final Duration retryAfter;

    public TokenRefreshDeferredException(String message, Duration retryAfter) {
        super(message);
        this.retryAfter = retryAfter;
    }

    /**
     * @return how long to wait before the next attempt, or null when nothing asks for a delay
     */
    public Duration retryAfter() {
        return retryAfter;
    }
}
