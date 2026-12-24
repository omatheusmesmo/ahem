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
import jakarta.ws.rs.core.Response;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.TokenRefreshFailures;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphOAuthClient.LongLivedTokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphOAuthClient.MeResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthApiClient.ShortLivedTokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramUnifiedGraphClient.AssignedAccount;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramUnifiedGraphClient.AssignedAccountsResponse;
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
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * A professional account, through either of Meta's two setups.
 * <p>
 * Instagram Login: the long-lived token is stored as both the access token and the refresh token, because Meta has no
 * separate refresh token and {@code ig_refresh_token} returns a new long-lived token. A token can be refreshed only
 * after it is 24 hours old, so the refresh window is 7 days before expiry and the minimum age is 24 hours.
 * <p>
 * Unified Login, chosen by a developer app with a configuration id: the Business Integration System User access token
 * lasts as long as the configuration says, often for ever. Ahem does not renew it, and the user reconnects when it
 * ends.
 */
@ApplicationScoped
@Priority(0)
public class InstagramOAuthProvider implements OAuthProviderPort {

    static final String PERSONAL_ACCOUNT_MESSAGE = "This Instagram account is personal. In the Instagram app, "
            + "open Settings and activity, then Account type and tools, and switch to a professional account "
            + "(Creator or Business). Connect the account again after the switch.";

    private static final String AUTHORIZE_URL = "https://www.instagram.com/oauth/authorize";
    private static final String UNIFIED_AUTHORIZE_URL = "https://www.facebook.com/dialog/oauth";
    private static final String ASSIGNED_ACCOUNT_FIELDS = "id,username";
    private static final int TOKEN_ERROR_CODE = 190;
    private static final String IDENTITY_FIELDS = "user_id,username,account_type";
    private static final Duration RENEWAL_WINDOW = Duration.ofDays(7);

    private final InstagramOAuthApiClient oauthApi;
    private final InstagramGraphOAuthClient graphOAuth;
    private final InstagramUnifiedGraphClient unifiedGraph;
    private final OAuthConfig config;
    private final InstagramNetworkConfig instagramConfig;
    private final Clock clock;

    InstagramOAuthProvider(
            @RestClient InstagramOAuthApiClient oauthApi,
            @RestClient InstagramGraphOAuthClient graphOAuth,
            @RestClient InstagramUnifiedGraphClient unifiedGraph,
            OAuthConfig config,
            InstagramNetworkConfig instagramConfig,
            Clock clock) {
        this.oauthApi = oauthApi;
        this.graphOAuth = graphOAuth;
        this.unifiedGraph = unifiedGraph;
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
        if (credentials.configurationId() != null) {
            return URI.create(UNIFIED_AUTHORIZE_URL
                    + "?client_id=" + encode(credentials.clientId())
                    + "&config_id=" + encode(credentials.configurationId())
                    + "&redirect_uri=" + encode(redirectUri.toString())
                    + "&response_type=code"
                    + "&state=" + encode(state));
        }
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
        if (credentials.configurationId() != null) {
            return exchangeUnifiedCode(credentials, code, redirectUri);
        }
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

    /**
     * A pasted token does not say which setup issued it. Instagram Login is asked first, and only a token that it
     * refuses is offered to Unified Login.
     */
    @Override
    public OAuthIdentity fetchIdentity(Secret accessToken) {
        try {
            return instagramLoginIdentity(accessToken);
        } catch (WebApplicationException refused) {
            if (!isClientError(refused)) {
                throw refused;
            }
            try {
                return unifiedIdentity(accessToken);
            } catch (WebApplicationException unknownToBoth) {
                refused.addSuppressed(unknownToBoth);
                throw refused;
            }
        }
    }

    @Override
    public OAuthIdentity fetchIdentity(OAuthTokens tokens) {
        return InstagramGraphs.UNIFIED_SCOPE.equals(tokens.grantedScopes())
                ? unifiedIdentity(tokens.accessToken())
                : instagramLoginIdentity(tokens.accessToken());
    }

    @Override
    public RefreshPolicy refreshPolicy() {
        return RefreshPolicy.refreshable(RENEWAL_WINDOW, config.oauth().warningWindow(), Duration.ofHours(24));
    }

    @Override
    public RefreshPolicy refreshPolicy(SocialAccount account) {
        return InstagramGraphs.isUnified(account)
                ? RefreshPolicy.reauthOnly(config.oauth().warningWindow())
                : refreshPolicy();
    }

    @Override
    public boolean acceptsPastedToken() {
        return true;
    }

    /**
     * Meta does not say when a pasted token ends. For Instagram Login, Ahem assumes one renewal window from now, so
     * the scheduled refresh renews it as soon as it is old enough, and the answer gives the real date. A Unified Login
     * token is not renewed and gets no date.
     */
    @Override
    public OAuthTokens pastedTokens(Secret token, OAuthIdentity identity) {
        if (InstagramGraphs.UNIFIED_SCOPE.equals(identity.grantedScopes())) {
            return unifiedTokens(token, null);
        }
        Instant expiry = clock.instant().plus(RENEWAL_WINDOW);
        return new OAuthTokens(token, expiry, token, expiry);
    }

    @Override
    public boolean refreshNeedsClient() {
        return false;
    }

    private OAuthTokens exchangeUnifiedCode(ResolvedClientCredentials credentials, String code, URI redirectUri) {
        LongLivedTokenResponse response = unifiedGraph.exchangeCode(instagramConfig.apiVersion(),
                credentials.clientId(), credentials.clientSecret().reveal(), redirectUri.toString(), code);
        if (response == null || response.accessToken() == null || response.accessToken().isBlank()) {
            throw new OAuthProviderException("Instagram did not return an access token");
        }
        Long expiresIn = response.expiresIn();
        Instant expiry = expiresIn == null || expiresIn <= 0 ? null : clock.instant().plusSeconds(expiresIn);
        return unifiedTokens(Secret.of(response.accessToken()), expiry);
    }

    private static OAuthTokens unifiedTokens(Secret token, Instant expiry) {
        return new OAuthTokens(token, expiry, null, null, InstagramGraphs.UNIFIED_SCOPE);
    }

    private OAuthIdentity instagramLoginIdentity(Secret accessToken) {
        MeResponse response = graphOAuth.me(instagramConfig.apiVersion(), IDENTITY_FIELDS, accessToken.reveal());
        if (response == null || response.userIdText() == null) {
            throw new OAuthProviderException("Instagram did not return an account id");
        }
        requireProfessional(response.accountType());
        return identity(response.userIdText(), response.username(), null);
    }

    private OAuthIdentity unifiedIdentity(Secret accessToken) {
        AssignedAccountsResponse response = unifiedGraph.assignedInstagramAccounts(
                instagramConfig.apiVersion(), ASSIGNED_ACCOUNT_FIELDS, accessToken.reveal());
        if (response == null || response.data() == null || response.data().isEmpty()) {
            throw new OAuthProviderException("Meta shared no Instagram account with this app. Connect again and "
                    + "select the business portfolio and the professional Instagram account.");
        }
        if (response.data().size() > 1 || (response.paging() != null && response.paging().next() != null)) {
            throw new OAuthProviderException("Meta shared more than one Instagram account with this token. Ahem "
                    + "connects one at a time: connect again and select only one Instagram account.");
        }
        AssignedAccount account = response.data().getFirst();
        if (account.id() == null || account.id().isBlank()) {
            throw new OAuthProviderException("Instagram did not return an account id");
        }
        return identity(account.id(), account.username(), InstagramGraphs.UNIFIED_SCOPE);
    }

    private static OAuthIdentity identity(String id, String username, String grantedScopes) {
        boolean unnamed = username == null || username.isBlank();
        return new OAuthIdentity(id, unnamed ? id : "@" + username, unnamed ? id : username, grantedScopes);
    }

    private static boolean isClientError(WebApplicationException failure) {
        Response response = failure.getResponse();
        if (response == null) {
            return false;
        }
        int status = response.getStatus();
        return status >= 400 && status < 500 && status != 429;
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
