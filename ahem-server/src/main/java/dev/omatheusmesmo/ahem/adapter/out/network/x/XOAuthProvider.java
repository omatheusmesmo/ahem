package dev.omatheusmesmo.ahem.adapter.out.network.x;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.TokenRefreshFailures;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthApiClient.TokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthApiClient.UserData;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthApiClient.UserMeResponse;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.oauth.OAuthIdentity;
import dev.omatheusmesmo.ahem.application.oauth.OAuthProviderException;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.application.oauth.RefreshPolicy;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;

@ApplicationScoped
@Priority(0)
public class XOAuthProvider implements OAuthProviderPort {

    private static final String SCOPES = "tweet.read tweet.write users.read media offline.access";
    private static final Set<String> PREMIUM_SUBSCRIPTIONS = Set.of("Basic", "Premium", "PremiumPlus");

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
    public URI authorizationUri(ResolvedClientCredentials credentials, String state, String pkceChallenge, URI redirectUri) {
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
    public OAuthTokens exchangeCode(ResolvedClientCredentials credentials, String code, String pkceVerifier, URI redirectUri) {
        TokenResponse response = api.token(
                basicAuthorization(credentials),
                "authorization_code",
                code,
                pkceVerifier,
                redirectUri.toString(),
                null);
        return toTokens(response);
    }

    @Override
    public OAuthTokens refresh(ResolvedClientCredentials credentials, Secret refreshToken) {
        try {
            TokenResponse response = api.token(
                    basicAuthorization(credentials), "refresh_token", null, null, null, refreshToken.reveal());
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
        UserMeResponse response = api.usersMe("Bearer " + accessToken.reveal(), "username,name,subscription_type");
        if (response.data() == null || response.data().id() == null) {
            throw new IllegalStateException("X users/me returned no identity");
        }
        String handle = response.data().username() == null ? "" : "@" + response.data().username();
        boolean longPosts = longPosts(response.data()).orElse(false);
        return new OAuthIdentity(response.data().id(), handle, response.data().name(), null, longPosts);
    }

    @Override
    public boolean readsLongPosts() {
        return true;
    }

    @Override
    public Optional<Boolean> fetchLongPosts(Secret accessToken) {
        UserMeResponse response = api.usersMe("Bearer " + accessToken.reveal(), "subscription_type");
        return Optional.ofNullable(response.data()).flatMap(XOAuthProvider::longPosts);
    }

    private static Optional<Boolean> longPosts(UserData user) {
        return Optional.ofNullable(user.subscriptionType()).map(PREMIUM_SUBSCRIPTIONS::contains);
    }

    /**
     * X does not say that revoking one token ends the other, so both are sent, the refresh token first. A failure
     * on one does not stop the other.
     */
    @Override
    public void revoke(ResolvedClientCredentials credentials, Secret accessToken, Secret refreshToken) {
        if (credentials == null) {
            throw new OAuthProviderException("No developer app is available to revoke the X tokens with");
        }
        String authorization = basicAuthorization(credentials);
        RuntimeException first = null;
        for (Secret token : Stream.of(refreshToken, accessToken).filter(Objects::nonNull).toList()) {
            try {
                api.revoke(authorization, token.reveal());
            } catch (RuntimeException failure) {
                first = first == null ? failure : first;
            }
        }
        if (first != null) {
            throw first;
        }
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

    private static String basicAuthorization(ResolvedClientCredentials credentials) {
        String pair = credentials.clientId() + ":" + credentials.clientSecret().reveal();
        return "Basic " + Base64.getEncoder().encodeToString(pair.getBytes(StandardCharsets.UTF_8));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
