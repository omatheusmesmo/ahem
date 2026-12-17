package dev.omatheusmesmo.ahem.application.oauth;

import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.port.OAuthPendingRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.quarkus.arc.All;

/**
 * Coordinates the OAuth authorization code flow across all registered {@link OAuthProviderPort}
 * adapters.
 */
@ApplicationScoped
public class OAuthService {

    private static final Logger LOG = Logger.getLogger(OAuthService.class);

    private final Map<Network, OAuthProviderPort> providers;
    private final OAuthPendingRepository pendingRepository;
    private final AccountService accountService;
    private final OAuthConfig config;
    private final Clock clock;
    private final SecureRandom random;

    public OAuthService(
            @All List<OAuthProviderPort> providers,
            OAuthPendingRepository pendingRepository,
            AccountService accountService,
            OAuthConfig config,
            Clock clock) {
        Map<Network, OAuthProviderPort> byNetwork = new EnumMap<>(Network.class);
        for (OAuthProviderPort provider : providers) {
            byNetwork.put(provider.network(), provider);
        }
        this.providers = Map.copyOf(byNetwork);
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
        URI redirectUri = redirectUri(network);
        pendingRepository.save(new OAuthPending(state, network, verifier, redirectUri, now, expiresAt));
        URI authorizationUri = provider.authorizationUri(state, challenge, redirectUri);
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
            LOG.warnf("OAuth code exchange failed for %s (%s)", NetworkClientSettings.slug(network),
                    failure.getClass().getSimpleName());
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
            LOG.warnf("OAuth identity lookup failed for %s (%s)", NetworkClientSettings.slug(network),
                    failure.getClass().getSimpleName());
            throw new OAuthProviderException(
                    "OAuth identity lookup failed for " + NetworkClientSettings.slug(network), failure);
        }
    }

    private OAuthProviderPort requireConfiguredProvider(Network network) {
        NetworkClientSettings.requireConfigured(config, network);
        OAuthProviderPort provider = providers.get(network);
        if (provider == null) {
            throw new NetworkNotConfiguredException(network,
                    "OAuth provider for " + NetworkClientSettings.slug(network) + " is not available");
        }
        return provider;
    }

    private URI redirectUri(Network network) {
        String base = config.publicBaseUrl().strip();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return URI.create(base + "/oauth/callback/" + NetworkClientSettings.slug(network));
    }

    private static String sanitize(String value) {
        return value.replaceAll("[\\r\\n]", " ").strip();
    }
}
