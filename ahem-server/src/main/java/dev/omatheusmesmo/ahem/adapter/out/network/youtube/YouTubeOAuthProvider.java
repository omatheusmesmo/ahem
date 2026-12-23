package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.Logger;
import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.out.network.TokenRefreshFailures;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.GoogleOAuthApiClient.TokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.ChannelItem;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.ChannelsResponse;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeNetworkConfig;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.oauth.OAuthIdentity;
import dev.omatheusmesmo.ahem.application.oauth.OAuthProviderException;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.application.oauth.RefreshPolicy;
import dev.omatheusmesmo.ahem.application.oauth.TokenRefusedException;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;

@ApplicationScoped
@Priority(0)
public class YouTubeOAuthProvider implements OAuthProviderPort {

    public static final String ANALYTICS_SCOPE = "https://www.googleapis.com/auth/yt-analytics.readonly";

    static final String INVALID_GRANT_HINT = "Google OAuth refresh failed with invalid_grant. "
            + "Common causes: the OAuth consent screen is in Testing status (7 day refresh token expiry), "
            + "access was revoked in Google Security settings, or the refresh token was unused for 6 months. "
            + "Reconnect the account and prefer the Personal user type (or External In Production).";

    private static final Logger LOG = Logger.getLogger(YouTubeOAuthProvider.class);
    private static final String AUTHORIZE_URL = "https://accounts.google.com/o/oauth2/v2/auth";

    private final GoogleOAuthApiClient oauthApi;
    private final YouTubeApiClient youtubeApi;
    private final OAuthConfig config;
    private final YouTubeNetworkConfig youtubeConfig;
    private final Clock clock;

    YouTubeOAuthProvider(
            @RestClient GoogleOAuthApiClient oauthApi,
            @RestClient YouTubeApiClient youtubeApi,
            OAuthConfig config,
            YouTubeNetworkConfig youtubeConfig,
            Clock clock) {
        this.oauthApi = oauthApi;
        this.youtubeApi = youtubeApi;
        this.config = config;
        this.youtubeConfig = youtubeConfig;
        this.clock = clock;
    }

    @Override
    public Network network() {
        return Network.YOUTUBE;
    }

    @Override
    public URI authorizationUri(String state, String pkceChallenge, URI redirectUri) {
        ResolvedClientCredentials credentials = NetworkClientSettings.requireConfigured(config, network());
        return URI.create(AUTHORIZE_URL
                + "?response_type=code"
                + "&client_id=" + encode(credentials.clientId())
                + "&redirect_uri=" + encode(redirectUri.toString())
                + "&state=" + encode(state)
                + "&scope=" + encode(requestedScopes())
                + "&access_type=offline"
                + "&prompt=consent"
                + "&code_challenge=" + encode(pkceChallenge)
                + "&code_challenge_method=S256");
    }

    @Override
    public OAuthTokens exchangeCode(String code, String pkceVerifier, URI redirectUri) {
        ResolvedClientCredentials credentials = NetworkClientSettings.requireConfigured(config, network());
        TokenResponse response = oauthApi.token(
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
            TokenResponse response = oauthApi.token(
                    "refresh_token",
                    null,
                    null,
                    null,
                    credentials.clientId(),
                    credentials.clientSecret(),
                    refreshToken.reveal());
            return toTokens(response);
        } catch (WebApplicationException failure) {
            OAuthProviderException classified = TokenRefreshFailures.classify(network(), failure,
                    TokenRefreshFailures::isInvalidGrant, clock);
            if (classified instanceof TokenRefusedException) {
                throw new TokenRefusedException(INVALID_GRANT_HINT);
            }
            throw classified;
        }
    }

    @Override
    public OAuthIdentity fetchIdentity(Secret accessToken) {
        ChannelsResponse response = youtubeApi.channels("Bearer " + accessToken.reveal(), "snippet", true);
        if (response == null || response.items() == null || response.items().isEmpty()) {
            throw new OAuthProviderException("YouTube did not return a channel for the authorized account");
        }
        ChannelItem channel = response.items().getFirst();
        if (channel == null || channel.id() == null || channel.id().isBlank()) {
            throw new OAuthProviderException("YouTube channel lookup returned no channel id");
        }
        String title = channel.snippet() == null ? null : channel.snippet().title();
        String customUrl = channel.snippet() == null ? null : channel.snippet().customUrl();
        String handle = resolveHandle(customUrl, title, channel.id());
        String displayName = title != null && !title.isBlank() ? title : handle;
        return new OAuthIdentity(channel.id(), handle, displayName);
    }

    @Override
    public RefreshPolicy refreshPolicy() {
        return RefreshPolicy.refreshable(config.oauth().refreshWindow(), config.oauth().warningWindow());
    }

    @Override
    public void revoke(Secret accessToken, Secret refreshToken) {
        Secret target = refreshToken != null ? refreshToken : accessToken;
        if (target == null) {
            return;
        }
        try {
            RestResponse<Void> response = oauthApi.revoke(target.reveal());
            if (response.getStatus() >= 400) {
                LOG.warnf("Google OAuth token revocation returned HTTP %d; proceeding with local purge",
                        response.getStatus());
            }
        } catch (WebApplicationException failure) {
            LOG.warnf("Google OAuth token revocation returned HTTP %d; proceeding with local purge",
                    failure.getResponse().getStatus());
        }
    }

    private OAuthTokens toTokens(TokenResponse response) {
        if (response == null || response.accessToken() == null || response.accessToken().isBlank()) {
            throw new OAuthProviderException("Google OAuth did not return an access token");
        }
        Instant now = clock.instant();
        Instant accessExpiry = response.expiresIn() == null ? null : now.plusSeconds(response.expiresIn());
        Secret refreshSecret = response.refreshToken() == null || response.refreshToken().isBlank()
                ? null
                : Secret.of(response.refreshToken());
        return new OAuthTokens(Secret.of(response.accessToken()), accessExpiry, refreshSecret, null, response.scope());
    }

    String requestedScopes() {
        String configured = youtubeConfig.scopes() == null ? "" : youtubeConfig.scopes().trim();
        if (!youtubeConfig.analyticsEnabled()) {
            return configured;
        }
        String[] tokens = configured.isEmpty() ? new String[0] : configured.split("[\\s,]+");
        for (String token : tokens) {
            if (ANALYTICS_SCOPE.equals(token)) {
                return configured;
            }
        }
        return configured.isEmpty() ? ANALYTICS_SCOPE : configured + " " + ANALYTICS_SCOPE;
    }

    private static String resolveHandle(String customUrl, String title, String channelId) {
        if (customUrl != null && !customUrl.isBlank()) {
            String trimmed = customUrl.trim();
            return trimmed.startsWith("@") ? trimmed : "@" + trimmed;
        }
        if (title != null && !title.isBlank()) {
            return title.trim();
        }
        return channelId;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
