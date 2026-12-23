package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.TokenRefreshFailures;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphOAuthClient.LongLivedTokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphOAuthClient.MeResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthApiClient.ShortLivedTokenResponse;
import dev.omatheusmesmo.ahem.application.network.instagram.InstagramNetworkConfig;
import dev.omatheusmesmo.ahem.application.oauth.ConnectionFailure;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.oauth.OAuthIdentity;
import dev.omatheusmesmo.ahem.application.oauth.OAuthProviderException;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.application.oauth.RefreshPolicy;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;

/**
 * Instagram Login for a professional account. The long-lived token is stored as both the access
 * token and the refresh token: Meta has no separate refresh token, and
 * {@code ig_refresh_token} returns a new long-lived token. A token can be refreshed only after it
 * is 24 hours old, so the refresh window is 7 days before expiry and the minimum age is 24 hours.
 */
@ApplicationScoped
@Priority(0)
public class InstagramOAuthProvider implements OAuthProviderPort {

    static final String PERSONAL_ACCOUNT_MESSAGE = "This Instagram account is personal. In the Instagram app, "
            + "open Settings and activity, then Account type and tools, and switch to a professional account "
            + "(Creator or Business). Connect the account again after the switch.";

    private static final String AUTHORIZE_URL = "https://www.instagram.com/oauth/authorize";
    private static final int TOKEN_ERROR_CODE = 190;
    private static final String IDENTITY_FIELDS = "user_id,username,account_type";
    private static final Duration RENEWAL_WINDOW = Duration.ofDays(7);

    private final InstagramOAuthApiClient oauthApi;
    private final InstagramGraphOAuthClient graphOAuth;
    private final OAuthConfig config;
    private final InstagramNetworkConfig instagramConfig;
    private final Clock clock;

    InstagramOAuthProvider(
            @RestClient InstagramOAuthApiClient oauthApi,
            @RestClient InstagramGraphOAuthClient graphOAuth,
            OAuthConfig config,
            InstagramNetworkConfig instagramConfig,
            Clock clock) {
        this.oauthApi = oauthApi;
        this.graphOAuth = graphOAuth;
        this.config = config;
        this.instagramConfig = instagramConfig;
        this.clock = clock;
    }

    @Override
    public Network network() {
        return Network.INSTAGRAM;
    }

    @Override
    public URI authorizationUri(ResolvedClientCredentials credentials, String state, String pkceChallenge, URI redirectUri) {
        return URI.create(AUTHORIZE_URL
                + "?client_id=" + encode(credentials.clientId())
                + "&redirect_uri=" + encode(redirectUri.toString())
                + "&response_type=code"
                + "&scope=" + encode(instagramConfig.scopes())
                + "&state=" + encode(state)
                + "&enable_fb_login=0");
    }

    @Override
    public OAuthTokens exchangeCode(ResolvedClientCredentials credentials, String code, String pkceVerifier, URI redirectUri) {
        ShortLivedTokenResponse shortLived = oauthApi.accessToken(
                credentials.clientId(),
                credentials.clientSecret().reveal(),
                "authorization_code",
                redirectUri.toString(),
                code);
        String shortToken = shortLived == null ? null : shortLived.token();
        if (shortToken == null) {
            throw new OAuthProviderException("Instagram did not return an access token");
        }
        LongLivedTokenResponse longLived = graphOAuth.exchangeLongLived(
                "ig_exchange_token", credentials.clientSecret().reveal(), shortToken);
        return toLongLivedTokens(longLived);
    }

    @Override
    public OAuthTokens refresh(ResolvedClientCredentials credentials, Secret refreshToken) {
        try {
            LongLivedTokenResponse response = graphOAuth.refreshAccessToken("ig_refresh_token",
                    refreshToken.reveal());
            return toLongLivedTokens(response);
        } catch (WebApplicationException failure) {
            throw TokenRefreshFailures.classify(network(), failure,
                    body -> body.getField("error").getField("code").asInt(0) == TOKEN_ERROR_CODE, clock);
        }
    }

    @Override
    public OAuthIdentity fetchIdentity(Secret accessToken) {
        MeResponse response = graphOAuth.me(instagramConfig.apiVersion(), IDENTITY_FIELDS, accessToken.reveal());
        if (response == null || response.userIdText() == null) {
            throw new OAuthProviderException("Instagram did not return an account id");
        }
        requireProfessional(response.accountType());
        String handle = response.username() == null || response.username().isBlank()
                ? response.userIdText()
                : "@" + response.username();
        String displayName = response.username() == null || response.username().isBlank()
                ? response.userIdText()
                : response.username();
        return new OAuthIdentity(response.userIdText(), handle, displayName);
    }

    @Override
    public RefreshPolicy refreshPolicy() {
        return RefreshPolicy.refreshable(RENEWAL_WINDOW, config.oauth().warningWindow(), Duration.ofHours(24));
    }

    @Override
    public boolean acceptsPastedToken() {
        return true;
    }

    /**
     * Instagram does not say when a pasted token ends. Ahem assumes one renewal window from now, so the scheduled
     * refresh renews it as soon as it is old enough, and the answer gives the real date.
     */
    @Override
    public OAuthTokens pastedTokens(Secret token) {
        Instant expiry = clock.instant().plus(RENEWAL_WINDOW);
        return new OAuthTokens(token, expiry, token, expiry);
    }

    @Override
    public boolean refreshNeedsClient() {
        return false;
    }

    private OAuthTokens toLongLivedTokens(LongLivedTokenResponse response) {
        if (response == null || response.accessToken() == null || response.accessToken().isBlank()) {
            throw new OAuthProviderException("Instagram did not return a long-lived access token");
        }
        Instant now = clock.instant();
        Instant expiry = response.expiresIn() == null ? null : now.plusSeconds(response.expiresIn());
        Secret token = Secret.of(response.accessToken());
        return new OAuthTokens(token, expiry, token, expiry);
    }

    private static void requireProfessional(String accountType) {
        if (accountType == null) {
            throw new OAuthProviderException(PERSONAL_ACCOUNT_MESSAGE, ConnectionFailure.PERSONAL_ACCOUNT);
        }
        String normalized = accountType.trim().toUpperCase(Locale.ROOT);
        if (!"BUSINESS".equals(normalized) && !"MEDIA_CREATOR".equals(normalized)) {
            throw new OAuthProviderException(PERSONAL_ACCOUNT_MESSAGE, ConnectionFailure.PERSONAL_ACCOUNT);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
