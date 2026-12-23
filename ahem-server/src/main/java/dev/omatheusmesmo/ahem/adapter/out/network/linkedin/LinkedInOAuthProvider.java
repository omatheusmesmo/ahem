package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.stream.Collectors;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.TokenRefreshFailures;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthApiClient.TokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInUserInfoApiClient.UserInfoResponse;
import dev.omatheusmesmo.ahem.application.network.linkedin.LinkedInNetworkConfig;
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
public class LinkedInOAuthProvider implements OAuthProviderPort {

    public static final String ANALYTICS_SCOPE = "r_member_postAnalytics";

    private static final String AUTHORIZE_URL = "https://www.linkedin.com/oauth/v2/authorization";

    private final LinkedInOAuthApiClient tokenApi;
    private final LinkedInUserInfoApiClient userInfoApi;
    private final OAuthConfig config;
    private final LinkedInNetworkConfig linkedInConfig;
    private final Clock clock;

    LinkedInOAuthProvider(
            @RestClient LinkedInOAuthApiClient tokenApi,
            @RestClient LinkedInUserInfoApiClient userInfoApi,
            OAuthConfig config,
            LinkedInNetworkConfig linkedInConfig,
            Clock clock) {
        this.tokenApi = tokenApi;
        this.userInfoApi = userInfoApi;
        this.config = config;
        this.linkedInConfig = linkedInConfig;
        this.clock = clock;
    }

    @Override
    public Network network() {
        return Network.LINKEDIN;
    }

    @Override
    public URI authorizationUri(ResolvedClientCredentials client, String state, String pkceChallenge, URI redirectUri) {
        ResolvedClientCredentials credentials = effective(client);
        return URI.create(AUTHORIZE_URL
                + "?response_type=code"
                + "&client_id=" + encode(credentials.clientId())
                + "&redirect_uri=" + encode(redirectUri.toString())
                + "&state=" + encode(state)
                + "&scope=" + encode(scopesFor(client)));
    }

    @Override
    public OAuthTokens exchangeCode(ResolvedClientCredentials client, String code, String pkceVerifier, URI redirectUri) {
        ResolvedClientCredentials credentials = effective(client);
        TokenResponse response = tokenApi.accessToken(
                "authorization_code",
                code,
                redirectUri.toString(),
                credentials.clientId(),
                credentials.clientSecret().reveal(),
                null);
        return toTokens(response);
    }

    @Override
    public OAuthTokens refresh(ResolvedClientCredentials client, Secret refreshToken) {
        ResolvedClientCredentials credentials = effective(client);
        try {
            TokenResponse response = tokenApi.accessToken(
                    "refresh_token",
                    null,
                    null,
                    credentials.clientId(),
                    credentials.clientSecret().reveal(),
                    refreshToken.reveal());
            return toTokens(response);
        } catch (WebApplicationException failure) {
            throw TokenRefreshFailures.classify(network(), failure,
                    body -> TokenRefreshFailures.isInvalidGrant(body)
                            || TokenRefreshFailures.isInvalidRequest(body, "invalid, expired or revoked"),
                    clock);
        }
    }

    @Override
    public OAuthIdentity fetchIdentity(Secret accessToken) {
        UserInfoResponse response = userInfoApi.userinfo("Bearer " + accessToken.reveal());
        if (response.sub() == null || response.sub().isBlank()) {
            throw new IllegalStateException("LinkedIn userinfo returned no subject");
        }
        String urn = "urn:li:person:" + response.sub();
        String handle = response.name() != null && !response.name().isBlank() ? response.name() : urn;
        return new OAuthIdentity(urn, handle, response.name());
    }

    @Override
    public RefreshPolicy refreshPolicy() {
        return RefreshPolicy.reauthOnly(Duration.ofDays(7));
    }

    /**
     * The instance may ask for the analytics scope with a second app of its own. The app of a user is used as it is.
     */
    private ResolvedClientCredentials effective(ResolvedClientCredentials client) {
        if (client.instanceApp() && requestsAnalyticsScope() && linkedInConfig.hasAnalyticsCredentials()) {
            return new ResolvedClientCredentials(
                    linkedInConfig.analytics().clientId().orElseThrow().strip(),
                    Secret.of(linkedInConfig.analytics().clientSecret().orElseThrow().strip()), true);
        }
        return client;
    }

    /**
     * The analytics permission belongs to a product the app of a user may not have, and asking for it would fail the
     * whole authorization.
     */
    private String scopesFor(ResolvedClientCredentials client) {
        if (client.instanceApp()) {
            return linkedInConfig.scopes();
        }
        return Arrays.stream(linkedInConfig.scopes().strip().split("[\\s,]++"))
                .filter(scope -> !ANALYTICS_SCOPE.equals(scope))
                .collect(Collectors.joining(" "));
    }

    private boolean requestsAnalyticsScope() {
        String scopes = linkedInConfig.scopes();
        if (scopes == null || scopes.isBlank()) {
            return false;
        }
        for (String token : scopes.trim().split("[\\s,]+")) {
            if (ANALYTICS_SCOPE.equals(token)) {
                return true;
            }
        }
        return false;
    }

    private OAuthTokens toTokens(TokenResponse response) {
        Instant now = clock.instant();
        Instant accessExpiry = response.expiresIn() == null ? null : now.plusSeconds(response.expiresIn());
        Secret refreshSecret = response.refreshToken() == null ? null : Secret.of(response.refreshToken());
        Instant refreshExpiry = response.refreshTokenExpiresIn() == null ? null
                : now.plusSeconds(response.refreshTokenExpiresIn());
        return new OAuthTokens(Secret.of(response.accessToken()), accessExpiry, refreshSecret, refreshExpiry,
                response.scope());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
