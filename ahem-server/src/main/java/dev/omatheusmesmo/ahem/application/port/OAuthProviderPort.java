package dev.omatheusmesmo.ahem.application.port;

import java.net.URI;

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

    URI authorizationUri(String state, String pkceChallenge, URI redirectUri);

    OAuthTokens exchangeCode(String code, String pkceVerifier, URI redirectUri);

    OAuthTokens refresh(Secret refreshToken);

    OAuthIdentity fetchIdentity(Secret accessToken);

    RefreshPolicy refreshPolicy();

    default void revoke(Secret accessToken, Secret refreshToken) {
    }
}
