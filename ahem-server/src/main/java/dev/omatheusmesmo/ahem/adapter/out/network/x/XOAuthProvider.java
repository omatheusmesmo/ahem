package dev.omatheusmesmo.ahem.adapter.out.network.x;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.TokenRefreshFailures;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthApiClient.TokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthApiClient.UserMeResponse;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.oauth.OAuthIdentity;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.application.oauth.RefreshPolicy;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;

@ApplicationScoped
@Priority(0)
public class XOAuthProvider implements OAuthProviderPort {

    private static final String SCOPES = "tweet.read tweet.write users.read media offline.access";

    private final XOAuthApiClient api;
    private final OAuthConfig config;
    private final Clock clock;

    XOAuthProvider(@RestClient XOAuthApiClient api, OAuthConfig config, Clock clock) {
        this.api = api;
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
        return URI.create("https://x.com/i/oauth2/authorize"
                + "?response_type=code"
                + "&client_id=" + encode(credentials.clientId())
                + "&redirect_uri=" + encode(redirectUri.toString())
                + "&state=" + encode(state)
                + "&code_challenge=" + encode(pkceChallenge)
                + "&code_challenge_method=S256"
                + "&scope=" + encode(SCOPES));
    }

    @Override
    public OAuthTokens exchangeCode(String code, String pkceVerifier, URI redirectUri) {
        ResolvedClientCredentials credentials = NetworkClientSettings.requireConfigured(config, network());
        TokenResponse response = api.token(
                "authorization_code",
                code,
                pkceVerifier,
                redirectUri.toString(),
                credentials.clientId(),
                credentials.clientSecret(),
                null);
        return toTokens(response);
    }

    @Override
    public OAuthTokens refresh(Secret refreshToken) {
        ResolvedClientCredentials credentials = NetworkClientSettings.requireConfigured(config, network());
        try {
            TokenResponse response = api.token(
                    "refresh_token", null, null, null, credentials.clientId(), credentials.clientSecret(),
                    refreshToken.reveal());
            return toTokens(response);
        } catch (WebApplicationException failure) {
            throw TokenRefreshFailures.classify(network(), failure,
                    body -> TokenRefreshFailures.isInvalidGrant(body)
                            || TokenRefreshFailures.isInvalidRequest(body, "token was invalid"),
                    clock);
        }
    }

    @Override
    public OAuthIdentity fetchIdentity(Secret accessToken) {
        UserMeResponse response = api.usersMe("Bearer " + accessToken.reveal(), "username,name");
        if (response.data() == null || response.data().id() == null) {
            throw new IllegalStateException("X users/me returned no identity");
        }
        String handle = response.data().username() == null ? "" : "@" + response.data().username();
        return new OAuthIdentity(response.data().id(), handle, response.data().name());
    }

    @Override
    public RefreshPolicy refreshPolicy() {
        return RefreshPolicy.refreshable(config.oauth().refreshWindow(), config.oauth().warningWindow());
    }

    private OAuthTokens toTokens(TokenResponse response) {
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
