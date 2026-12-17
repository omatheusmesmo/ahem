package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.OAuthPendingRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.quarkus.arc.All;

/**
 * Refreshes expiring OAuth credentials and prunes expired pending authorization states.
 */
@ApplicationScoped
public class TokenRefreshService {

    private static final Logger LOG = Logger.getLogger(TokenRefreshService.class);
    private static final int BATCH_SIZE = 50;

    private final SocialAccountRepository accounts;
    private final AccountService accountService;
    private final CredentialVault vault;
    private final OAuthPendingRepository pendingRepository;
    private final Map<Network, OAuthProviderPort> providers;
    private final OAuthConfig config;
    private final Clock clock;

    public TokenRefreshService(
            SocialAccountRepository accounts,
            AccountService accountService,
            CredentialVault vault,
            OAuthPendingRepository pendingRepository,
            @All List<OAuthProviderPort> providers,
            OAuthConfig config,
            Clock clock) {
        this.accounts = accounts;
        this.accountService = accountService;
        this.vault = vault;
        this.pendingRepository = pendingRepository;
        Map<Network, OAuthProviderPort> byNetwork = new EnumMap<>(Network.class);
        for (OAuthProviderPort provider : providers) {
            byNetwork.put(provider.network(), provider);
        }
        this.providers = Map.copyOf(byNetwork);
        this.config = config;
        this.clock = clock;
    }

    public void refreshExpiringTokens() {
        Instant now = clock.instant();
        pendingRepository.deleteExpired(now);

        int page = 0;
        List<SocialAccount> batch;
        do {
            batch = accounts.list(new PageRequest(page, BATCH_SIZE));
            for (SocialAccount account : batch) {
                if (account.status() == AccountStatus.ACTIVE) {
                    processAccount(account, now);
                }
            }
            page++;
        } while (batch.size() == BATCH_SIZE);
    }

    private void processAccount(SocialAccount account, Instant now) {
        OAuthProviderPort provider = providers.get(account.network());
        if (provider == null || !NetworkClientSettings.isConfigured(config, account.network())) {
            return;
        }
        Optional<Credential> access = vault.read(account.id(), CredentialKind.ACCESS_TOKEN);
        RefreshPolicy policy = provider.refreshPolicy();

        if (!policy.refreshable()) {
            if (access.isEmpty() || (access.get().expiresAt() != null && !access.get().expiresAt().isAfter(now))) {
                accountService.markNeedsReauth(account.id());
            }
            return;
        }

        Duration window = policy.refreshBeforeExpiry() != null
                ? policy.refreshBeforeExpiry()
                : config.oauth().refreshWindow();
        boolean needsRefresh = access.isEmpty()
                || (access.get().expiresAt() != null && !access.get().expiresAt().isAfter(now.plus(window)));
        if (!needsRefresh) {
            return;
        }

        Optional<Credential> refresh = vault.read(account.id(), CredentialKind.REFRESH_TOKEN);
        if (refresh.isEmpty() || (refresh.get().expiresAt() != null && !refresh.get().expiresAt().isAfter(now))) {
            LOG.warnf("Account %s on %s has no valid refresh token; marking NEEDS_REAUTH",
                    account.id(), NetworkClientSettings.slug(account.network()));
            accountService.markNeedsReauth(account.id());
            return;
        }

        try {
            OAuthTokens refreshed = provider.refresh(refresh.get().secret());
            accountService.storeRefreshedTokens(account.id(), refreshed);
        } catch (RuntimeException failure) {
            LOG.warnf("Token refresh failed for account %s on %s (%s); marking NEEDS_REAUTH",
                    account.id(), NetworkClientSettings.slug(account.network()), failure.getClass().getSimpleName());
            accountService.markNeedsReauth(account.id());
        }
    }
}
