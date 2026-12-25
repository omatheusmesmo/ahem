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
import dev.omatheusmesmo.ahem.application.port.OAuthProviderPort;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import io.quarkus.narayana.jta.QuarkusTransaction;

/**
 * Keeps {@link SocialAccount#longPosts()} current with a renewed access token. The network bills each read and a
 * token lasts hours, so an account is asked for at most once per {@link #INTERVAL}, whether or not the answer
 * arrives. No row is locked during the call, and nothing here fails the renewal that led to it.
 */
@ApplicationScoped
public class LongPostsRefresher {

    static final Duration INTERVAL = Duration.ofHours(24);

    private static final Logger LOG = Logger.getLogger(LongPostsRefresher.class);

    private final SocialAccountRepository accounts;
    private final OAuthProviderIndex providers;
    private final Clock clock;

    public LongPostsRefresher(SocialAccountRepository accounts, OAuthProviderIndex providers, Clock clock) {
        this.accounts = accounts;
        this.providers = providers;
        this.clock = clock;
    }

    public void afterRenewal(UUID accountId, Secret accessToken) {
        try {
            refresh(accountId, accessToken);
        } catch (RuntimeException failure) {
            LogFields.event("account.long_posts_check_failed")
                    .and(LogField.ACCOUNT_ID, accountId)
                    .and(LogField.REASON, failure.getClass().getSimpleName())
                    .log(LOG, Level.WARN, "long post permission not read, keeping the stored value");
        }
    }

    private void refresh(UUID accountId, Secret accessToken) {
        Optional<SocialAccount> account = accounts.findByIdAcrossOwners(accountId);
        if (account.isEmpty()) {
            return;
        }
        OAuthProviderPort provider = providers.require(account.get().network());
        if (!provider.readsLongPosts()
                || !accounts.claimLongPostsCheckAcrossOwners(accountId, clock.instant(), INTERVAL)) {
            return;
        }
        provider.fetchLongPosts(accessToken).ifPresent(allowed -> store(accountId, allowed));
    }

    private void store(UUID accountId, boolean allowed) {
        QuarkusTransaction.requiringNew().run(() -> {
            if (!accounts.lockConnected(accountId)) {
                return;
            }
            Instant now = clock.instant();
            accounts.findByIdAcrossOwners(accountId)
                    .filter(account -> account.longPosts() != allowed)
                    .ifPresent(account -> accounts.save(account.withLongPosts(allowed, now)));
        });
    }
}
