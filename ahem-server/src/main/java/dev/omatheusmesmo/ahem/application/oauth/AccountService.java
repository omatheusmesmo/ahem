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
import dev.omatheusmesmo.ahem.application.limits.LimitsService;
import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.oauth.AccountChange.Kind;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.port.AccountHealthEnricher;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.MetricSnapshotRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.application.vault.CredentialDecryptionException;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderUnavailableException;
import dev.omatheusmesmo.ahem.application.vault.UnknownVaultKeyException;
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
    private final Map<Network, OAuthProviderPort> providers;
    private final List<AccountHealthEnricher> enrichers;
    private final OAuthConfig config;
    private final Event<AccountChange> changes;
    private final Clock clock;
    private final RefreshBackoff backoff;
    private final LimitsService limits;
    private final NetworkAppService apps;

    public AccountService(
            SocialAccountRepository accounts,
            CredentialVault vault,
            MetricSnapshotRepository metricSnapshots,
            OAuthProviderIndex providers,
            @All List<AccountHealthEnricher> enrichers,
            OAuthConfig config,
            Event<AccountChange> changes,
            Clock clock,
            LimitsService limits,
            RefreshBackoff backoff,
            NetworkAppService apps) {
        this.apps = apps;
        this.limits = limits;
        this.accounts = accounts;
        this.vault = vault;
        this.metricSnapshots = metricSnapshots;
        this.providers = providers.all();
        this.enrichers = List.copyOf(enrichers);
        this.config = config;
        this.changes = changes;
        this.clock = clock;
        this.backoff = backoff;
    }

    @Transactional
    public SocialAccount upsertConnectedAccount(UUID ownerId, UUID appId, Network network, OAuthIdentity identity,
            OAuthTokens tokens) {
        Instant now = clock.instant();
        Optional<SocialAccount> known = accounts.findByNetworkAndExternalId(ownerId, network, identity.externalId());
        if (known.isEmpty()) {
            limits.requireRoomForAccount(ownerId);
        }
        SocialAccount saved = known
                .flatMap(existing -> accounts.findByIdForUpdateAcrossOwners(existing.id()))
                .map(existing -> existing.reconnected(identity.handle(), identity.displayName(), now)
                        .withGrantedScopes(tokens.grantedScopes(), now))
                .orElseGet(() -> new SocialAccount(UUID.randomUUID(), ownerId, network, identity.externalId(),
                        identity.handle(), identity.displayName(), AccountStatus.ACTIVE, now, now,
                        tokens.grantedScopes()));
        saved = accounts.save(saved.withLongPosts(identity.longPosts(), now).connectedThrough(appId, now));
        backoff.clear(saved.id());
        vault.store(saved.id(), CredentialKind.ACCESS_TOKEN, tokens.accessToken(), tokens.accessTokenExpiresAt());
        if (tokens.refreshToken() != null) {
            vault.store(saved.id(), CredentialKind.REFRESH_TOKEN, tokens.refreshToken(), tokens.refreshTokenExpiresAt());
        }
        changes.fire(AccountChange.of(Kind.CONNECTED, saved));
        return saved;
    }

    @Transactional
    public void storeRefreshedTokens(UUID accountId, OAuthTokens tokens) {
        if (!accounts.lockConnected(accountId)) {
            return;
        }
        vault.store(accountId, CredentialKind.ACCESS_TOKEN, tokens.accessToken(), tokens.accessTokenExpiresAt());
        if (tokens.refreshToken() != null) {
            vault.store(accountId, CredentialKind.REFRESH_TOKEN, tokens.refreshToken(), tokens.refreshTokenExpiresAt());
        }
        Instant now = clock.instant();
        accounts.findByIdAcrossOwners(accountId).ifPresent(account -> {
            if (tokens.grantedScopes() != null && !tokens.grantedScopes().isBlank()) {
                accounts.save(account.withGrantedScopes(tokens.grantedScopes(), now));
            }
            changes.fire(AccountChange.of(Kind.REFRESHED, account));
        });
    }

    @Transactional
    public void markNeedsReauth(UUID accountId) {
        Instant now = clock.instant();
        accounts.findByIdAcrossOwners(accountId).ifPresent(account -> {
            if (account.status() != AccountStatus.NEEDS_REAUTH) {
                accounts.save(account.withStatus(AccountStatus.NEEDS_REAUTH, now));
                changes.fire(AccountChange.of(Kind.NEEDS_REAUTH, account));
            }
        });
    }

    public List<SocialAccount> list(UUID ownerId, PageRequest page) {
        return accounts.list(ownerId, page);
    }

    public Optional<SocialAccount> findById(UUID ownerId, UUID id) {
        return accounts.findById(ownerId, id);
    }

    /** For work that starts from a stored account id, such as publishing. */
    public Optional<SocialAccount> findByIdAcrossOwners(UUID id) {
        return accounts.findByIdAcrossOwners(id);
    }

    /**
     * Disconnects an account of this user. The token is not revoked at the network while another user holds the
     * same account through the same app, because a network may end every token of that account and app together.
     */
    public boolean delete(UUID ownerId, UUID id) {
        Optional<SocialAccount> found = accounts.findById(ownerId, id);
        if (found.isEmpty()) {
            return false;
        }
        SocialAccount account = found.get();
        boolean revocable = account.networkAppId() != null
                || !accounts.isSharedThroughInstanceAppAcrossOwners(ownerId, account.network(),
                        account.externalId());
        Secret access = vault.read(id, CredentialKind.ACCESS_TOKEN).map(Credential::secret).orElse(null);
        Secret refresh = vault.read(id, CredentialKind.REFRESH_TOKEN).map(Credential::secret).orElse(null);
        ResolvedClientCredentials client = revocable ? appForRevocation(account, true) : null;
        boolean deleted = purgeAccount(account);
        if (deleted && revocable) {
            revokeTokens(account, client, access, refresh);
        }
        return deleted;
    }

    /**
     * Disconnects an account of a user being deleted. The tokens are revoked first, so that a run that stops before
     * the purge revokes again instead of losing them. An unavailable key provider stops the deletion, unless
     * {@code giveUpOnKeys}.
     *
     * @return {@code false} when tokens were removed although they should have been revoked and were not
     */
    public boolean removeForDeletedUser(SocialAccount account, boolean giveUpOnKeys) {
        boolean revoked = true;
        boolean revocable = account.networkAppId() != null
                || !accounts.isSharedThroughInstanceAppAcrossOwners(account.ownerId(), account.network(),
                        account.externalId());
        if (revocable) {
            TokenRead access = readForRevocation(account.id(), CredentialKind.ACCESS_TOKEN, giveUpOnKeys);
            TokenRead refresh = readForRevocation(account.id(), CredentialKind.REFRESH_TOKEN, giveUpOnKeys);
            ResolvedClientCredentials client = appForRevocation(account, giveUpOnKeys);
            boolean sent = revokeTokens(account, client, access.token(), refresh.token());
            revoked = sent && access.readable() && refresh.readable();
        }
        purgeAccount(account);
        return revoked;
    }

    private record TokenRead(Secret token, boolean readable) {
    }

    private TokenRead readForRevocation(UUID accountId, CredentialKind kind, boolean giveUpOnKeys) {
        try {
            return new TokenRead(vault.read(accountId, kind).map(Credential::secret).orElse(null), true);
        } catch (CredentialDecryptionException unreadable) {
            return new TokenRead(null, false);
        } catch (KeyProviderUnavailableException | UnknownVaultKeyException unavailable) {
            if (!giveUpOnKeys) {
                throw unavailable;
            }
            return new TokenRead(null, false);
        }
    }

    private ResolvedClientCredentials appForRevocation(SocialAccount account, boolean giveUpOnKeys) {
        try {
            return apps.issuerCredentials(account).orElse(null);
        } catch (KeyProviderUnavailableException | UnknownVaultKeyException unavailable) {
            if (!giveUpOnKeys) {
                throw unavailable;
            }
            return null;
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private boolean revokeTokens(SocialAccount account, ResolvedClientCredentials client, Secret access,
            Secret refresh) {
        OAuthProviderPort provider = providers.get(account.network());
        if (provider == null || (access == null && refresh == null)) {
            return true;
        }
        try {
            provider.revoke(client, access, refresh);
            return true;
        } catch (RuntimeException failure) {
            LogFields.event("account.revoke_failed")
                    .and(LogField.ACCOUNT_ID, account.id())
                    .and(LogField.OWNER_ID, account.ownerId())
                    .and(LogField.NETWORK, account.network())
                    .and(LogField.REASON, failure.getClass().getSimpleName())
                    .log(LOG, Level.WARN, "tokens not revoked at the network");
            return false;
        }
    }

    @Transactional
    boolean purgeAccount(SocialAccount account) {
        if (!accounts.lockConnected(account.id())) {
            return false;
        }
        metricSnapshots.deleteNonManualByAccountAcrossOwners(account.id());
        vault.delete(account.id());
        boolean deleted = accounts.deleteById(account.ownerId(), account.id());
        if (deleted) {
            backoff.clear(account.id());
            changes.fire(AccountChange.of(Kind.DISCONNECTED, account));
        }
        return deleted;
    }

    @Transactional
    public List<AccountHealth> health(UUID ownerId, PageRequest page) {
        Instant now = clock.instant();
        return accounts.list(ownerId, page).stream()
                .map(account -> assessHealth(account, now))
                .toList();
    }

    /** For the instance health group, which must not name anybody's account. */
    @AcrossOwners
    @Transactional
    public List<AccountHealth> healthAcrossOwners(PageRequest page) {
        Instant now = clock.instant();
        return accounts.listAcrossOwners(page).stream()
                .map(account -> assessHealth(account, now))
                .toList();
    }

    /**
     * The state of the stored tokens alone, without the calls to the network that {@link #health} makes for
     * quotas. For the calendar, the accounts page and the expiry warnings.
     */
    @Transactional
    public List<AccountHealth> expiry(UUID ownerId, PageRequest page) {
        Instant now = clock.instant();
        return accounts.list(ownerId, page).stream()
                .map(account -> assessTokens(account, now))
                .toList();
    }

    @AcrossOwners
    @Transactional
    public List<AccountHealth> expiryAcrossOwners(PageRequest page) {
        Instant now = clock.instant();
        return accounts.listAcrossOwners(page).stream()
                .map(account -> assessTokens(account, now))
                .toList();
    }

    private AccountHealth assessHealth(SocialAccount account, Instant now) {
        AccountHealth health = assessTokens(account, now);
        if (backoff.isFailing(account.id())
                && (health.healthStatus() == AccountHealthStatus.HEALTHY
                        || health.healthStatus() == AccountHealthStatus.EXPIRING_SOON)) {
            health = health.withStatus(AccountHealthStatus.REFRESH_FAILING);
        }
        for (AccountHealthEnricher enricher : enrichers) {
            if (enricher.network() == account.network()) {
                health = enricher.enrich(health);
            }
        }
        return health;
    }

    private AccountHealth assessTokens(SocialAccount account, Instant now) {
        Optional<Credential> access = vault.read(account.id(), CredentialKind.ACCESS_TOKEN);
        Optional<Credential> refresh = vault.read(account.id(), CredentialKind.REFRESH_TOKEN);
        Instant accessExpiresAt = access.map(Credential::expiresAt).orElse(null);
        Instant refreshExpiresAt = refresh.map(Credential::expiresAt).orElse(null);
        OAuthProviderPort provider = providers.get(account.network());
        RefreshPolicy policy = provider != null ? provider.refreshPolicy(account) : null;
        return computeHealth(account, access.isPresent(), accessExpiresAt, refresh.isPresent(), refreshExpiresAt,
                policy, config.oauth().warningWindow(), now);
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
        boolean renewable = (policy == null || policy.refreshable()) && hasRefreshToken;
        Duration warningWindow = policy != null && policy.warningBeforeExpiry() != null
                ? policy.warningBeforeExpiry()
                : defaultWarningWindow;

        if (account.status() == AccountStatus.NEEDS_REAUTH) {
            Instant reauthBy = renewable
                    ? (refreshExpiresAt != null ? refreshExpiresAt : accessExpiresAt)
                    : accessExpiresAt;
            return new AccountHealth(account, AccountHealthStatus.NEEDS_REAUTH, accessExpiresAt, refreshExpiresAt,
                    reauthBy != null ? reauthBy : now, renewable);
        }

        if (!renewable) {
            AccountHealthStatus healthStatus;
            if (!hasAccessToken || (accessExpiresAt != null && !accessExpiresAt.isAfter(now))) {
                healthStatus = AccountHealthStatus.EXPIRED;
            } else if (accessExpiresAt != null && !accessExpiresAt.isAfter(now.plus(warningWindow))) {
                healthStatus = AccountHealthStatus.EXPIRING_SOON;
            } else {
                healthStatus = AccountHealthStatus.HEALTHY;
            }
            return new AccountHealth(account, healthStatus, accessExpiresAt, refreshExpiresAt, accessExpiresAt,
                    false);
        }

        AccountHealthStatus healthStatus;
        if (refreshExpiresAt != null && !refreshExpiresAt.isAfter(now)) {
            healthStatus = AccountHealthStatus.EXPIRED;
        } else if (refreshExpiresAt != null
                && !refreshExpiresAt.isAfter(now.plus(leadTime(policy, warningWindow)))) {
            healthStatus = AccountHealthStatus.EXPIRING_SOON;
        } else {
            healthStatus = AccountHealthStatus.HEALTHY;
        }
        return new AccountHealth(account, healthStatus, accessExpiresAt, refreshExpiresAt, refreshExpiresAt, true);
    }

    /**
     * A token that is renewed only shortly before it ends (Instagram) needs the user only once that renewal is a
     * day overdue, however long the warning window is.
     */
    private static Duration leadTime(RefreshPolicy policy, Duration warningWindow) {
        if (policy == null || policy.refreshBeforeExpiry() == null
                || policy.refreshBeforeExpiry().compareTo(Duration.ofDays(1)) <= 0) {
            return warningWindow;
        }
        Duration overdue = policy.refreshBeforeExpiry().minusDays(1);
        return overdue.compareTo(warningWindow) < 0 ? overdue : warningWindow;
    }
}
