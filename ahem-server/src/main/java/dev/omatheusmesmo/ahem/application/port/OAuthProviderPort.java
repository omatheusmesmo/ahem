package dev.omatheusmesmo.ahem.application.port;

import java.net.URI;
import java.util.Optional;

import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.oauth.OAuthIdentity;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.application.oauth.RefreshPolicy;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * Network-specific OAuth 2.0 flow details. Implementations are discovered via CDI {@code @All}.
 */
public interface OAuthProviderPort {

    Network network();

    URI authorizationUri(ResolvedClientCredentials client, String state, String pkceChallenge, URI redirectUri);

    OAuthTokens exchangeCode(ResolvedClientCredentials client, String code, String pkceVerifier, URI redirectUri);

    OAuthTokens refresh(ResolvedClientCredentials client, Secret refreshToken);

    OAuthIdentity fetchIdentity(Secret accessToken);

    /** The identity right after a code exchange, for a provider that needs more of the answer than the token. */
    default OAuthIdentity fetchIdentity(OAuthTokens tokens) {
        return fetchIdentity(tokens.accessToken());
    }

    /** Whether {@link #fetchLongPosts} can tell anything about an account of this network. */
    default boolean readsLongPosts() {
        return false;
    }

    /**
     * Asks the network again whether the account may write long posts.
     *
     * @return empty when the answer does not say, so that the stored value is kept
     */
    default Optional<Boolean> fetchLongPosts(Secret accessToken) {
        return Optional.empty();
    }

    RefreshPolicy refreshPolicy();

    /** The policy for one account, for a provider whose accounts do not all renew the same way. */
    default RefreshPolicy refreshPolicy(SocialAccount account) {
        return refreshPolicy();
    }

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
    default OAuthTokens pastedTokens(Secret token, OAuthIdentity identity) {
        throw new UnsupportedOperationException("No pasted token for " + network());
    }

    /** Whether {@link #refresh} needs the developer app that issued the token; when not, it receives null. */
    default boolean refreshNeedsClient() {
        return true;
    }
}
