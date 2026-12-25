package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderUnavailableException;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.quarkus.narayana.jta.QuarkusTransaction;

/**
 * The only place that spends a refresh token. Refresh tokens can be single use, so each operation
 * locks the account row in a transaction of its own, which serializes it across threads and server
 * instances, and then compares the access token the caller used with the stored one. The lock is
 * held during the call to the network, so it lasts as long as the timeouts of the OAuth REST client
 * allow.
 */
@ApplicationScoped
public class AccountTokenRefresher {

    private static final Logger LOG = Logger.getLogger(AccountTokenRefresher.class);

    private final SocialAccountRepository accounts;
    private final AccountService accountService;
    private final CredentialVault vault;
    private final OAuthProviderIndex providers;
    private final RefreshBackoff backoff;
    private final Clock clock;
    private final NetworkAppService apps;
    private final LongPostsRefresher longPosts;

    public AccountTokenRefresher(
            SocialAccountRepository accounts,
            AccountService accountService,
            CredentialVault vault,
            OAuthProviderIndex providers,
            NetworkAppService apps,
            RefreshBackoff backoff,
            Clock clock,
            LongPostsRefresher longPosts) {
        this.longPosts = longPosts;
        this.clock = clock;
        this.apps = apps;
        this.accounts = accounts;
        this.accountService = accountService;
        this.vault = vault;
        this.providers = providers;
        this.backoff = backoff;
    }

    /**
     * Replaces the access token the caller read, unless someone else already did.
     *
     * @param used the access token the caller read, or null when the account had none
     * @return false when the account has to be connected again and nothing was refreshed
     * @throws TokenRefusedException when the network refused the grant, after the account was marked
     * @throws NetworkNotConfiguredException when the developer app that connected the account is gone, after the
     *         account was marked
     * @throws TokenRefreshDeferredException when the refresh failed for a reason that may pass; the
     *         account keeps its status
     */
    public boolean refresh(UUID accountId, Secret used) {
        Outcome outcome = QuarkusTransaction.requiringNew().call(() -> refreshLocked(accountId, used));
        if (outcome.failure() != null) {
            throw outcome.failure();
        }
        if (outcome.renewed() != null) {
            longPosts.afterRenewal(accountId, outcome.renewed());
        }
        return outcome.usable();
    }

    /**
     * Marks the account as needing a new connection, only if the network refused the token that is
     * still the stored one.
     */
    public void markRefused(UUID accountId, Secret refused) {
        QuarkusTransaction.requiringNew().run(() -> {
            lock(accountId);
            if (isStored(accountId, refused)) {
                accountService.markNeedsReauth(accountId);
            }
        });
    }

    private Outcome refreshLocked(UUID accountId, Secret used) {
        SocialAccount account = lock(accountId);
        if (!isStored(accountId, used)) {
            return new Outcome(true, null, null);
        }
        if (account.status() == AccountStatus.NEEDS_REAUTH) {
            return new Outcome(false, null, null);
        }
        Duration held = backoff.remaining(accountId);
        if (held != null) {
            return new Outcome(false, deferred(account, "waiting after an earlier failure", held), null);
        }
        Optional<Credential> refreshToken = vault.read(accountId, CredentialKind.REFRESH_TOKEN);
        if (refreshToken.isEmpty()) {
            logFailure(account, "no refresh token", null);
            accountService.markNeedsReauth(accountId);
            return new Outcome(false, null, null);
        }
        OAuthProviderPort provider = providers.require(account.network());
        OAuthTokens tokens;
        try {
            tokens = provider.refresh(provider.refreshNeedsClient() ? apps.requireForAccount(account) : null,
                    refreshToken.get().secret());
        } catch (KeyProviderUnavailableException unavailable) {
            throw unavailable;
        } catch (TokenRefusedException | NetworkNotConfiguredException unusable) {
            logFailure(account, unusable.getClass().getSimpleName(), null);
            accountService.markNeedsReauth(accountId);
            backoff.clear(accountId);
            return new Outcome(false, unusable, null);
        } catch (RuntimeException failure) {
            Duration asked = failure instanceof TokenRefreshDeferredException later ? later.retryAfter() : null;
            Duration wait = backoff.failed(accountId, asked);
            logFailure(account, failure.getClass().getSimpleName(), clock.instant().plus(wait));
            return new Outcome(false, deferred(account, failure.getClass().getSimpleName(), wait), null);
        }
        accountService.storeRefreshedTokens(accountId, tokens);
        backoff.clear(accountId);
        return new Outcome(true, null, tokens.accessToken());
    }

    private static TokenRefreshDeferredException deferred(SocialAccount account, String reason, Duration wait) {
        return new TokenRefreshDeferredException("Token refresh on " + NetworkClientSettings.slug(account.network())
                + " did not complete (" + reason + "); it will be retried", wait);
    }

    private static void logFailure(SocialAccount account, String reason, Instant nextAttemptAt) {
        LogFields.event("account.refresh_failed")
                .and(LogField.ACCOUNT_ID, account.id())
                .and(LogField.OWNER_ID, account.ownerId())
                .and(LogField.NETWORK, account.network())
                .and(LogField.REASON, reason)
                .and(LogField.NEXT_ATTEMPT_AT, nextAttemptAt)
                .log(LOG, Level.WARN, "tokens not refreshed");
    }

    private SocialAccount lock(UUID accountId) {
        return accounts.findByIdForUpdateAcrossOwners(accountId)
                .orElseThrow(() -> new IllegalStateException("There is no account " + accountId));
    }

    private boolean isStored(UUID accountId, Secret token) {
        Optional<Secret> stored = vault.read(accountId, CredentialKind.ACCESS_TOKEN).map(Credential::secret);
        return token == null ? stored.isEmpty() : stored.filter(token::matches).isPresent();
    }

    private record Outcome(boolean usable, RuntimeException failure, Secret renewed) {
    }
}
