package dev.omatheusmesmo.ahem.support;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.TokenRefreshFailures;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.oauth.OAuthIdentity;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.application.oauth.RefreshPolicy;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.support.FakeOAuthClient.FakeIdentityResponse;
import dev.omatheusmesmo.ahem.support.FakeOAuthClient.FakeTokenResponse;

/**
 * Test-only refreshable {@link OAuthProviderPort} for {@link Network#X} backed by WireMock.
 */
@ApplicationScoped
@Priority(1)
public class FakeOAuthProvider implements OAuthProviderPort {

    private final FakeOAuthClient client;
    private final OAuthConfig config;
    private final Clock clock;

    public FakeOAuthProvider(@RestClient FakeOAuthClient client, OAuthConfig config, Clock clock) {
        this.client = client;
        this.config = config;
        this.clock = clock;
    }

    @Override
    public Network network() {
        return Network.X;
    }

    @Override
    public URI authorizationUri(String state, String pkceChallenge, URI redirectUri) {
        ResolvedClientCredentials credentials = NetworkClientSettings.requireConfigured(config, network());
        return URI.create("https://fake-oauth.test/authorize"
                + "?response_type=code"
                + "&client_id=" + encode(credentials.clientId())
                + "&redirect_uri=" + encode(redirectUri.toString())
                + "&state=" + encode(state)
                + "&code_challenge=" + encode(pkceChallenge)
                + "&code_challenge_method=S256");
    }

    @Override
    public OAuthTokens exchangeCode(String code, String pkceVerifier, URI redirectUri) {
        ResolvedClientCredentials credentials = NetworkClientSettings.requireConfigured(config, network());
        FakeTokenResponse response = client.exchangeCode("authorization_code", code, pkceVerifier,
                redirectUri.toString(), credentials.clientId(), credentials.clientSecret());
        return toTokens(response);
    }

    @Override
    public OAuthTokens refresh(Secret refreshToken) {
        ResolvedClientCredentials credentials = NetworkClientSettings.requireConfigured(config, network());
        try {
            FakeTokenResponse response = client.refreshToken("refresh_token", refreshToken.reveal(),
                    credentials.clientId(), credentials.clientSecret());
            return toTokens(response);
        } catch (WebApplicationException failure) {
            throw TokenRefreshFailures.classify(network(), failure, TokenRefreshFailures::isInvalidGrant, clock);
        }
    }

    @Override
    public OAuthIdentity fetchIdentity(Secret accessToken) {
        FakeIdentityResponse response = client.fetchIdentity("Bearer " + accessToken.reveal());
        return new OAuthIdentity(response.id(), response.handle(), response.displayName());
    }

    @Override
    public RefreshPolicy refreshPolicy() {
        return RefreshPolicy.refreshable(Duration.ofMinutes(30));
    }

    private OAuthTokens toTokens(FakeTokenResponse response) {
        Instant now = clock.instant();
        Instant accessExpiry = response.expiresIn() == null ? null : now.plusSeconds(response.expiresIn());
        Secret refreshSecret = response.refreshToken() == null ? null : Secret.of(response.refreshToken());
        Instant refreshExpiry = response.refreshTokenExpiresIn() == null ? null
                : now.plusSeconds(response.refreshTokenExpiresIn());
        return new OAuthTokens(Secret.of(response.accessToken()), accessExpiry, refreshSecret, refreshExpiry);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
