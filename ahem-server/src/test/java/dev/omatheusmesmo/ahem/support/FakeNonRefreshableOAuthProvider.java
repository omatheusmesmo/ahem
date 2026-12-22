package dev.omatheusmesmo.ahem.support;

import java.net.URI;
import java.time.Duration;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.oauth.OAuthIdentity;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.application.oauth.RefreshPolicy;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;

/**
 * Test-only non-refreshable {@link OAuthProviderPort} for {@link Network#INSTAGRAM}.
 */
@ApplicationScoped
@Priority(10)
public class FakeNonRefreshableOAuthProvider implements OAuthProviderPort {

    @Override
    public Network network() {
        return Network.INSTAGRAM;
    }

    @Override
    public URI authorizationUri(ResolvedClientCredentials credentials, String state, String pkceChallenge, URI redirectUri) {
        return URI.create("https://fake-ig.test/authorize?state=" + state);
    }

    @Override
    public OAuthTokens exchangeCode(ResolvedClientCredentials credentials, String code, String pkceVerifier, URI redirectUri) {
        throw new UnsupportedOperationException("Not used in test");
    }

    @Override
    public OAuthTokens refresh(ResolvedClientCredentials credentials, Secret refreshToken) {
        throw new AssertionError("refresh() must never be called for a non-refreshable provider");
    }

    @Override
    public OAuthIdentity fetchIdentity(Secret accessToken) {
        throw new UnsupportedOperationException("Not used in test");
    }

    @Override
    public RefreshPolicy refreshPolicy() {
        return RefreshPolicy.reauthOnly(Duration.ofDays(7));
    }
}
