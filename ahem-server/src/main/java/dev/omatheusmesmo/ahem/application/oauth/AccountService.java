package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.transaction.Transactional;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.oauth.AccountChange.Kind;
import dev.omatheusmesmo.ahem.application.port.AccountHealthEnricher;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.port.YouTubeQuotaRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.quarkus.arc.All;

/**
 * Manages connected social accounts, atomic persistence of their credentials, and credential health
 * reporting.
 */
@ApplicationScoped
public class AccountService {

    private static final Logger LOG = Logger.getLogger(AccountService.class);

    private final SocialAccountRepository accounts;
    private final CredentialVault vault;
    private final MetricSnapshotRepository metricSnapshots;
    private final YouTubeQuotaRepository youtubeQuota;
    private final Map<Network, OAuthProviderPort> providers;
    private final List<AccountHealthEnricher> enrichers;
    private final OAuthConfig config;
    private final Event<AccountChange> changes;
    private final Clock clock;

    public AccountService(
            SocialAccountRepository accounts,
            CredentialVault vault,
            MetricSnapshotRepository metricSnapshots,
            YouTubeQuotaRepository youtubeQuota,
            OAuthProviderIndex providers,
            @All List<AccountHealthEnricher> enrichers,
            OAuthConfig config,
            Event<AccountChange> changes,
            Clock clock) {
        this.accounts = accounts;
        this.vault = vault;
        this.metricSnapshots = metricSnapshots;
        this.youtubeQuota = youtubeQuota;
        this.providers = providers.all();
        this.enrichers = List.copyOf(enrichers);
        this.config = config;
        this.changes = changes;
        this.clock = clock;
    }

    @Transactional
    public SocialAccount upsertConnectedAccount(Network network, OAuthIdentity identity, OAuthTokens tokens) {
        Instant now = clock.instant();
        SocialAccount saved = accounts.findByNetworkAndExternalId(network, identity.externalId())
                .flatMap(existing -> accounts.findByIdForUpdate(existing.id()))
                .map(existing -> existing.reconnected(identity.handle(), identity.displayName(), now)
                        .withGrantedScopes(tokens.grantedScopes(), now))
                .orElseGet(() -> new SocialAccount(UUID.randomUUID(), network, identity.externalId(),
                        identity.handle(), identity.displayName(), AccountStatus.ACTIVE, now, now,
                        tokens.grantedScopes()));
        saved = accounts.save(saved);
        vault.store(saved.id(), CredentialKind.ACCESS_TOKEN, tokens.accessToken(), tokens.accessTokenExpiresAt());
        if (tokens.refreshToken() != null) {
            vault.store(saved.id(), CredentialKind.REFRESH_TOKEN, tokens.refreshToken(), tokens.refreshTokenExpiresAt());
        }
        changes.fire(new AccountChange(Kind.CONNECTED, saved.id(), network));
        return saved;
    }

    @Transactional
    public void storeRefreshedTokens(UUID accountId, OAuthTokens tokens) {
        vault.store(accountId, CredentialKind.ACCESS_TOKEN, tokens.accessToken(), tokens.accessTokenExpiresAt());
        if (tokens.refreshToken() != null) {
            vault.store(accountId, CredentialKind.REFRESH_TOKEN, tokens.refreshToken(), tokens.refreshTokenExpiresAt());
        }
        Instant now = clock.instant();
        accounts.findById(accountId).ifPresent(account -> {
            if (tokens.grantedScopes() != null && !tokens.grantedScopes().isBlank()) {
                accounts.save(account.withGrantedScopes(tokens.grantedScopes(), now));
            }
            changes.fire(new AccountChange(Kind.REFRESHED, accountId, account.network()));
        });
    }

    @Transactional
    public void markNeedsReauth(UUID accountId) {
        Instant now = clock.instant();
        accounts.findById(accountId).ifPresent(account -> {
            if (account.status() != AccountStatus.NEEDS_REAUTH) {
                accounts.save(account.withStatus(AccountStatus.NEEDS_REAUTH, now));
                changes.fire(new AccountChange(Kind.NEEDS_REAUTH, accountId, account.network()));
            }
        });
    }

    public List<SocialAccount> list(PageRequest page) {
        return accounts.list(page);
    }

    public Optional<SocialAccount> findById(UUID id) {
        return accounts.findById(id);
    }

    public boolean delete(UUID id) {
        Optional<SocialAccount> found = accounts.findById(id);
        if (found.isEmpty()) {
            return false;
        }
        revokeTokens(found.get());
        return purgeAccount(id, found.get().network());
    }

    private void revokeTokens(SocialAccount account) {
        OAuthProviderPort provider = providers.get(account.network());
        if (provider == null) {
            return;
        }
        Secret access = vault.read(account.id(), CredentialKind.ACCESS_TOKEN).map(Credential::secret).orElse(null);
        Secret refresh = vault.read(account.id(), CredentialKind.REFRESH_TOKEN).map(Credential::secret).orElse(null);
        if (access == null && refresh == null) {
            return;
        }
        try {
            provider.revoke(access, refresh);
        } catch (RuntimeException failure) {
            LogFields.event("account.revoke_failed")
                    .and(LogField.ACCOUNT_ID, account.id())
                    .and(LogField.NETWORK, account.network())
                    .and(LogField.REASON, failure.getClass().getSimpleName())
                    .log(LOG, Level.WARN, "tokens not revoked at the network, deleted here anyway");
        }
    }

    @Transactional
    boolean purgeAccount(UUID id, Network network) {
        metricSnapshots.deleteNonManualByAccountAcrossOwners(id);
        youtubeQuota.deleteByAccount(id);
        vault.delete(id);
        boolean deleted = accounts.deleteById(id);
        if (deleted) {
            changes.fire(new AccountChange(Kind.DISCONNECTED, id, network));
        }
        return deleted;
    }

    @Transactional
    public List<AccountHealth> health(PageRequest page) {
        Instant now = clock.instant();
        return accounts.list(page).stream()
                .map(account -> assessHealth(account, now))
                .toList();
    }

    private AccountHealth assessHealth(SocialAccount account, Instant now) {
        Optional<Credential> access = vault.read(account.id(), CredentialKind.ACCESS_TOKEN);
        Optional<Credential> refresh = vault.read(account.id(), CredentialKind.REFRESH_TOKEN);
        Instant accessExpiresAt = access.map(Credential::expiresAt).orElse(null);
        Instant refreshExpiresAt = refresh.map(Credential::expiresAt).orElse(null);
        OAuthProviderPort provider = providers.get(account.network());
        RefreshPolicy policy = provider != null ? provider.refreshPolicy() : null;
        AccountHealth health = computeHealth(account, access.isPresent(), accessExpiresAt, refresh.isPresent(),
                refreshExpiresAt, policy, config.oauth().warningWindow(), now);
        for (AccountHealthEnricher enricher : enrichers) {
            if (enricher.network() == account.network()) {
                health = enricher.enrich(health);
            }
        }
        return health;
    }

    static AccountHealth computeHealth(
            SocialAccount account,
            boolean hasAccessToken,
            Instant accessExpiresAt,
            boolean hasRefreshToken,
            Instant refreshExpiresAt,
            RefreshPolicy policy,
            Duration defaultWarningWindow,
            Instant now) {
        boolean refreshable = policy == null || policy.refreshable();
        Duration warningWindow = policy != null && policy.warningBeforeExpiry() != null
                ? policy.warningBeforeExpiry()
                : defaultWarningWindow;

        if (account.status() == AccountStatus.NEEDS_REAUTH) {
            Instant reauthBy = refreshable
                    ? (refreshExpiresAt != null ? refreshExpiresAt : accessExpiresAt)
                    : accessExpiresAt;
            return new AccountHealth(account, AccountHealthStatus.NEEDS_REAUTH, accessExpiresAt, refreshExpiresAt,
                    reauthBy != null ? reauthBy : now);
        }

        if (!refreshable) {
            AccountHealthStatus healthStatus;
            if (!hasAccessToken || (accessExpiresAt != null && !accessExpiresAt.isAfter(now))) {
                healthStatus = AccountHealthStatus.EXPIRED;
            } else if (accessExpiresAt != null && !accessExpiresAt.isAfter(now.plus(warningWindow))) {
                healthStatus = AccountHealthStatus.EXPIRING_SOON;
            } else {
                healthStatus = AccountHealthStatus.HEALTHY;
            }
            return new AccountHealth(account, healthStatus, accessExpiresAt, refreshExpiresAt, accessExpiresAt);
        }

        AccountHealthStatus healthStatus;
        if (!hasAccessToken && !hasRefreshToken) {
            healthStatus = AccountHealthStatus.EXPIRED;
        } else if (refreshExpiresAt != null && !refreshExpiresAt.isAfter(now)) {
            healthStatus = AccountHealthStatus.EXPIRED;
        } else if ((!hasAccessToken || (accessExpiresAt != null && !accessExpiresAt.isAfter(now)))
                && !hasRefreshToken) {
            healthStatus = AccountHealthStatus.EXPIRED;
        } else if (refreshExpiresAt != null && !refreshExpiresAt.isAfter(now.plus(warningWindow))) {
            healthStatus = AccountHealthStatus.EXPIRING_SOON;
        } else {
            healthStatus = AccountHealthStatus.HEALTHY;
        }
        return new AccountHealth(account, healthStatus, accessExpiresAt, refreshExpiresAt, refreshExpiresAt);
    }
}
