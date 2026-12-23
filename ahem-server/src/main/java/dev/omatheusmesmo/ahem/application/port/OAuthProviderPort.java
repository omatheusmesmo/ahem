package dev.omatheusmesmo.ahem.application.port;

import java.net.URI;

import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.oauth.OAuthIdentity;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.application.oauth.RefreshPolicy;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;

/**
 * Network-specific OAuth 2.0 flow details. Implementations are discovered via CDI {@code @All}.
 */
public interface OAuthProviderPort {

    Network network();

    URI authorizationUri(ResolvedClientCredentials client, String state, String pkceChallenge, URI redirectUri);

    OAuthTokens exchangeCode(ResolvedClientCredentials client, String code, String pkceVerifier, URI redirectUri);

    OAuthTokens refresh(ResolvedClientCredentials client, Secret refreshToken);

    OAuthIdentity fetchIdentity(Secret accessToken);

    RefreshPolicy refreshPolicy();

    /**
     * Revokes the tokens at the network, where it supports that. Either token may be null.
     *
     * @param client the developer app that issued the tokens, or null when it is not available any more
     */
    default void revoke(ResolvedClientCredentials client, Secret accessToken, Secret refreshToken) {
    }

    /** Whether a token the owner generated at the network and pasted into Ahem connects an account. */
    default boolean acceptsPastedToken() {
        return false;
    }

    /** What to store for a pasted token, for a provider that {@link #acceptsPastedToken() accepts} one. */
    default OAuthTokens pastedTokens(Secret token) {
        throw new UnsupportedOperationException("No pasted token for " + network());
    }

    /** Whether {@link #refresh} needs the developer app that issued the token; when not, it receives null. */
    default boolean refreshNeedsClient() {
        return true;
    }
}
