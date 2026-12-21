package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Instant;
import java.util.Objects;

import dev.omatheusmesmo.ahem.domain.Secret;

/**
 * OAuth credentials returned by a provider on code exchange or token refresh.
 */
public record OAuthTokens(
        Secret accessToken,
        Instant accessTokenExpiresAt,
        Secret refreshToken,
        Instant refreshTokenExpiresAt,
        String grantedScopes) {

    public OAuthTokens {
        Objects.requireNonNull(accessToken, "accessToken");
    }

    public OAuthTokens(
            Secret accessToken,
            Instant accessTokenExpiresAt,
            Secret refreshToken,
            Instant refreshTokenExpiresAt) {
        this(accessToken, accessTokenExpiresAt, refreshToken, refreshTokenExpiresAt, null);
    }

    public OAuthTokens(Secret accessToken, Instant accessTokenExpiresAt) {
        this(accessToken, accessTokenExpiresAt, null, null, null);
    }
}
