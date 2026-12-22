package dev.omatheusmesmo.ahem.application.oauth;

import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.port.OAuthPendingRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * Coordinates the OAuth authorization code flow across all registered {@link OAuthProviderPort}
 * adapters.
 */
@ApplicationScoped
public class OAuthService {

    private static final Logger LOG = Logger.getLogger(OAuthService.class);

    private final OAuthProviderIndex providers;
    private final OAuthPendingRepository pendingRepository;
    private final AccountService accountService;
    private final OAuthConfig config;
    private final Clock clock;
    private final SecureRandom random;

    public OAuthService(
            OAuthProviderIndex providers,
            OAuthPendingRepository pendingRepository,
            AccountService accountService,
            OAuthConfig config,
            Clock clock) {
        this.providers = providers;
        this.pendingRepository = pendingRepository;
        this.accountService = accountService;
        this.config = config;
        this.clock = clock;
        this.random = new SecureRandom();
    }

    public OAuthAuthorization startConnect(Network network) {
        Objects.requireNonNull(network, "network");
        OAuthProviderPort provider = requireConfiguredProvider(network);
        Instant now = clock.instant();
        Instant expiresAt = now.plus(config.oauth().pendingTtl());
        String state = Pkce.generateState(random);
        String verifier = Pkce.generateVerifier(random);
        String challenge = Pkce.codeChallenge(verifier);
        URI redirectUri = URI.create(callbackUrl(network));
        pendingRepository.save(new OAuthPending(state, network, verifier, redirectUri, now, expiresAt));
        URI authorizationUri = provider.authorizationUri(state, challenge, redirectUri);
        LogFields.event("account.connect_started")
                .and(LogField.NETWORK, network)
                .log(LOG, Level.INFO, "account connection started");
        return new OAuthAuthorization(authorizationUri, expiresAt);
    }

    public SocialAccount completeCallback(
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
        if (pending.network() != network) {
            throw new OAuthCallbackException("OAuth state does not belong to " + NetworkClientSettings.slug(network));
        }
        Instant now = clock.instant();
        if (!pending.expiresAt().isAfter(now)) {
            throw new OAuthCallbackException("OAuth authorization has expired");
        }
        if (error != null && !error.isBlank()) {
            throw new OAuthCallbackException("Provider rejected authorization: " + sanitize(error));
        }
        if (code == null || code.isBlank()) {
            throw new OAuthCallbackException("Missing OAuth authorization code");
        }
        OAuthProviderPort provider = requireConfiguredProvider(network);
        OAuthTokens tokens = exchangeCode(provider, network, code, pending);
        OAuthIdentity identity = fetchIdentity(provider, network, tokens);
        return accountService.upsertConnectedAccount(network, identity, tokens);
    }

    private OAuthTokens exchangeCode(
            OAuthProviderPort provider,
            Network network,
            String code,
            OAuthPending pending) {
        try {
            return provider.exchangeCode(code, pending.pkceVerifier(), pending.redirectUri());
        } catch (OAuthProviderException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            logFailure(network, "code exchange", failure);
            throw new OAuthProviderException(
                    "OAuth code exchange failed for " + NetworkClientSettings.slug(network), failure);
        }
    }

    private OAuthIdentity fetchIdentity(OAuthProviderPort provider, Network network, OAuthTokens tokens) {
        try {
            return provider.fetchIdentity(tokens.accessToken());
        } catch (OAuthProviderException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            logFailure(network, "identity lookup", failure);
            throw new OAuthProviderException(
                    "OAuth identity lookup failed for " + NetworkClientSettings.slug(network), failure);
        }
    }

    private static void logFailure(Network network, String operation, RuntimeException failure) {
        LogFields.event("account.connect_failed")
                .and(LogField.NETWORK, network)
                .and(LogField.REASON, operation + ": " + failure.getClass().getSimpleName())
                .log(LOG, Level.WARN, "account not connected");
    }

    private OAuthProviderPort requireConfiguredProvider(Network network) {
        NetworkClientSettings.requireConfigured(config, network);
        return providers.require(network);
    }

    /** The callback address that has to be registered in the developer application of the network. */
    public String callbackUrl(Network network) {
        String base = config.publicBaseUrl().strip();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/oauth/callback/" + NetworkClientSettings.slug(network);
    }

    private static String sanitize(String value) {
        return value.replaceAll("[\\r\\n]", " ").strip();
    }
}
