package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderUnavailableException;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * Refreshes expiring OAuth credentials.
 */
@ApplicationScoped
public class TokenRefreshService {

    private static final Logger LOG = Logger.getLogger(TokenRefreshService.class);
    private static final int BATCH_SIZE = 50;

    private final OwnerScope ownerScope;

    private final SocialAccountRepository accounts;
    private final AccountService accountService;
    private final CredentialVault vault;
    private final Map<Network, OAuthProviderPort> providers;
    private final NetworkAppService apps;
    private final OAuthConfig config;
    private final Clock clock;

    public TokenRefreshService(
            SocialAccountRepository accounts,
            AccountService accountService,
            CredentialVault vault,
            OAuthProviderIndex providers,
            NetworkAppService apps,
            OAuthConfig config,
            Clock clock,
            OwnerScope ownerScope) {
        this.ownerScope = ownerScope;
        this.accounts = accounts;
        this.accountService = accountService;
        this.vault = vault;
        this.providers = providers.all();
        this.apps = apps;
        this.config = config;
        this.clock = clock;
    }

    public void refreshExpiringTokens() {
        Instant now = clock.instant();
        int page = 0;
        List<SocialAccount> batch;
        do {
            batch = accounts.listAcrossOwners(new PageRequest(page, BATCH_SIZE));
            for (SocialAccount account : batch) {
                if (account.status() == AccountStatus.ACTIVE) {
                    refreshSafely(account, now);
                }
            }
            page++;
        } while (batch.size() == BATCH_SIZE);
    }

    private void refreshSafely(SocialAccount account, Instant now) {
        try {
            ownerScope.actingAs(account.ownerId(), () -> {
                processAccount(account, now);
                return null;
            });
        } catch (RuntimeException failure) {
            LOG.warnf("Token refresh skipped for account %s on %s (%s); it is tried again at the next run",
                    account.id(), NetworkClientSettings.slug(account.network()), failure.getClass().getSimpleName());
        }
    }

    private void processAccount(SocialAccount account, Instant now) {
        OAuthProviderPort provider = providers.get(account.network());
        if (provider == null) {
            return;
        }
        Optional<ResolvedClientCredentials> client = apps.forAccount(account);
        if (client.isEmpty()) {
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

        Duration minAge = policy.minAgeBeforeRefresh();
        Instant updatedAt = refresh.get().updatedAt();
        if (minAge != null && updatedAt != null && updatedAt.plus(minAge).isAfter(now)) {
            return;
        }

        try {
            OAuthTokens refreshed = provider.refresh(client.get(), refresh.get().secret());
            accountService.storeRefreshedTokens(account.id(), refreshed);
        } catch (KeyProviderUnavailableException unavailable) {
            throw unavailable;
        } catch (RuntimeException failure) {
            LOG.warnf("Token refresh failed for account %s on %s (%s); marking NEEDS_REAUTH",
                    account.id(), NetworkClientSettings.slug(account.network()), failure.getClass().getSimpleName());
            accountService.markNeedsReauth(account.id());
        }
    }
}
