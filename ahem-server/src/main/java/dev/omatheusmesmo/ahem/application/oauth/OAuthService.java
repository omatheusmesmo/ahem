package dev.omatheusmesmo.ahem.application.oauth;

import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.limits.LimitsService;
import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthPendingRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.application.port.TokenErrorReader;
import dev.omatheusmesmo.ahem.application.port.TokenErrorReader.Refusal;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * Coordinates the OAuth authorization code flow across all registered {@link OAuthProviderPort}
 * adapters.
 */
@ApplicationScoped
public class OAuthService {

    private static final Logger LOG = Logger.getLogger(OAuthService.class);

    private final OwnerScope ownerScope;

    private final OAuthProviderIndex providers;
    private final OAuthPendingRepository pendingRepository;
    private final AccountService accountService;
    private final AppUserRepository users;
    private final NetworkAppService apps;
    private final OAuthConfig config;
    private final Clock clock;
    private final SecureRandom random;

    private final LimitsService limits;
    private final TokenErrorReader tokenErrors;

    public OAuthService(
            OAuthProviderIndex providers,
            OAuthPendingRepository pendingRepository,
            AccountService accountService,
            AppUserRepository users,
            NetworkAppService apps,
            OAuthConfig config,
            Clock clock,
            LimitsService limits,
            TokenErrorReader tokenErrors,
            OwnerScope ownerScope) {
        this.ownerScope = ownerScope;
        this.tokenErrors = tokenErrors;
        this.limits = limits;
        this.providers = providers;
        this.pendingRepository = pendingRepository;
        this.accountService = accountService;
        this.users = users;
        this.apps = apps;
        this.config = config;
        this.clock = clock;
        this.random = new SecureRandom();
    }

    public OAuthAuthorization startConnect(UUID ownerId, Network network) {
        return startConnect(ownerId, network, null);
    }

    /**
     * @param source the developer app to use, or null for the app of the user if there is one
     */
    public OAuthAuthorization startConnect(UUID ownerId, Network network, AppSource source) {
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(network, "network");
        AppConnection app = apps.forConnection(ownerId, network, source);
        OAuthProviderPort provider = providers.require(network);
        if (accountService.list(ownerId, PageRequest.first(PageRequest.MAX_SIZE)).stream()
                .noneMatch(account -> account.network() == network)) {
            limits.requireFreeAccountSlot(ownerId);
        }
        Instant now = clock.instant();
        Instant expiresAt = now.plus(config.oauth().pendingTtl());
        String state = Pkce.generateState(random);
        String verifier = Pkce.generateVerifier(random);
        String challenge = Pkce.codeChallenge(verifier);
        URI redirectUri = URI.create(callbackUrl(network));
        pendingRepository.save(new OAuthPending(state, ownerId, network, verifier, redirectUri, now,
                expiresAt, app.appId()));
        URI authorizationUri = provider.authorizationUri(app.credentials(), state, challenge, redirectUri);
        LogFields.event("account.connect_started")
                .and(LogField.OWNER_ID, ownerId)
                .and(LogField.NETWORK, network)
                .log(LOG, Level.INFO, "account connection started");
        return new OAuthAuthorization(authorizationUri, expiresAt);
    }

    /**
     * Whether an anonymous callback of {@code state} should be asked for again by a page of this site, so that the
     * browser sends the session cookie along.
     *
     * @param fromAnotherSite whether the browser said that the request came from another site
     */
    public boolean shouldContinueOnThisSite(String state, boolean fromAnotherSite) {
        if (state == null || state.isBlank()) {
            return false;
        }
        return pendingRepository.find(state)
                .map(pending -> fromAnotherSite
                        || ownerScope.actingAs(pending.ownerId(), () -> needsSignedInUser(pending)))
                .orElse(false);
    }

    /**
     * Only an instance administrator may finish a connection without a session: whoever else starts one could
     * send the link to somebody and receive that person's account.
     */
    private boolean needsSignedInUser(OAuthPending pending) {
        return !users.findById(pending.ownerId()).map(AppUser::isInstanceAdmin).orElse(false);
    }

    /**
     * Finishes a connection. The account goes to the user who started it, never to whoever opens the callback.
     *
     * @param signedInUserId the user of the request that opened the callback, or null for an anonymous one
     */
    public SocialAccount completeCallback(
            UUID signedInUserId,
            Network network,
            String code,
            String state,
            String error,
            String errorDescription) {
        Objects.requireNonNull(network, "network");
        if (state == null || state.isBlank()) {
            throw new OAuthCallbackException("Missing OAuth state");
        }
        OAuthPending pending = pendingRepository.consume(state)
                .orElseThrow(() -> new OAuthCallbackException("Unknown or already used OAuth state"));
        return ownerScope.actingAs(pending.ownerId(),
                () -> complete(pending, signedInUserId, network, code, error, errorDescription));
    }

    private SocialAccount complete(OAuthPending pending, UUID signedInUserId, Network network, String code,
            String error, String errorDescription) {
        requireSameUser(signedInUserId, pending);
        if (pending.network() != network) {
            throw new OAuthCallbackException("OAuth state does not belong to " + NetworkClientSettings.slug(network));
        }
        Instant now = clock.instant();
        if (!pending.expiresAt().isAfter(now)) {
            throw new OAuthCallbackException("OAuth authorization has expired");
        }
        if (error != null && !error.isBlank()) {
            throw new OAuthCallbackException("Provider rejected authorization: " + sanitize(error),
                    ConnectionFailure.ofRedirectError(error));
        }
        if (code == null || code.isBlank()) {
            throw new OAuthCallbackException("Missing OAuth authorization code");
        }
        OAuthProviderPort provider = providers.require(network);
        ResolvedClientCredentials client = apps.credentials(pending.ownerId(), network, pending.networkAppId())
                .orElseThrow(() -> new OAuthCallbackException(
                        "The developer app of this connection is not available any more"));
        OAuthTokens tokens = exchangeCode(provider, client, network, code, pending);
        OAuthIdentity identity = fetchIdentity(provider, pending, tokens);
        return accountService.upsertConnectedAccount(pending.ownerId(), pending.networkAppId(), network, identity,
                tokens);
    }

    private void requireSameUser(UUID signedInUserId, OAuthPending pending) {
        boolean refused = signedInUserId == null
                ? needsSignedInUser(pending)
                : !signedInUserId.equals(pending.ownerId());
        if (refused) {
            throw new OAuthCallbackException(
                    "This connection was started by another user; sign in as that user and start it again");
        }
        if (!users.findById(pending.ownerId()).map(AppUser::isActive).orElse(false)) {
            throw new OAuthCallbackException("The user who started this connection is disabled");
        }
    }

    private OAuthTokens exchangeCode(
            OAuthProviderPort provider,
            ResolvedClientCredentials client,
            Network network,
            String code,
            OAuthPending pending) {
        try {
            return provider.exchangeCode(client, code, pending.pkceVerifier(), pending.redirectUri());
        } catch (OAuthProviderException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            logFailure(pending, "code exchange", failure);
            ConnectionFailure cause = tokenErrors.errorCode(failure)
                    .map(ConnectionFailure::ofTokenError)
                    .orElse(ConnectionFailure.UNKNOWN);
            throw new OAuthProviderException(
                    "OAuth code exchange failed for " + NetworkClientSettings.slug(network), failure, cause);
        }
    }

    private OAuthIdentity fetchIdentity(OAuthProviderPort provider, OAuthPending pending, OAuthTokens tokens) {
        Network network = pending.network();
        try {
            return provider.fetchIdentity(tokens.accessToken());
        } catch (OAuthProviderException failure) {
            if (failure.failure() != ConnectionFailure.NO_CHANNEL) {
                throw failure;
            }
            logFailure(pending, "identity lookup: no channel");
            throw identityRefused(network, ConnectionFailure.NO_CHANNEL);
        } catch (RuntimeException failure) {
            Optional<Refusal> refusal = tokenErrors.refusal(failure).filter(Refusal::isClientError);
            if (refusal.isPresent()) {
                Refusal answer = refusal.get();
                logFailure(pending, "identity lookup: HTTP " + answer.status());
                throw identityRefused(network,
                        ConnectionFailure.ofIdentityRefusal(network, answer.status(), answer.reason()));
            }
            logFailure(pending, "identity lookup", failure);
            throw new OAuthProviderException(
                    "OAuth identity lookup failed for " + NetworkClientSettings.slug(network), failure);
        }
    }

    /** A refusal is the answer to this callback, not a failure of a gateway, so it is not a 502. */
    private static OAuthCallbackException identityRefused(Network network, ConnectionFailure cause) {
        return new OAuthCallbackException(
                "OAuth identity lookup was refused by " + NetworkClientSettings.slug(network), cause);
    }

    private static void logFailure(OAuthPending pending, String operation, RuntimeException failure) {
        logFailure(pending, operation + ": " + failure.getClass().getSimpleName());
    }

    private static void logFailure(OAuthPending pending, String reason) {
        LogFields.event("account.connect_failed")
                .and(LogField.OWNER_ID, pending.ownerId())
                .and(LogField.NETWORK, pending.network())
                .and(LogField.REASON, reason)
                .log(LOG, Level.WARN, "account not connected");
    }

    /** The callback address that has to be registered in the developer application of the network. */
    public String callbackUrl(Network network) {
        return NetworkClientSettings.callbackUrl(config, network);
    }

    private static String sanitize(String value) {
        return value.replaceAll("[\\r\\n]", " ").strip();
    }
}
