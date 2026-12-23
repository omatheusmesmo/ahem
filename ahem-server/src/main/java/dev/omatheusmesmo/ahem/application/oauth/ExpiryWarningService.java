package dev.omatheusmesmo.ahem.application.oauth;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.notify.ConnectionExpiryPayload;
import dev.omatheusmesmo.ahem.application.notify.WebhookNotifier;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * Warns the owner on their webhook, once for each expiry, that a connection ends soon and only they can renew
 * it. The window is {@code ahem.oauth.warning-window}. A delivery that fails is tried again at the next run.
 */
@ApplicationScoped
public class ExpiryWarningService {

    public static final String EVENT_NAME = "account.connection_expiring";

    private static final Logger LOG = Logger.getLogger(ExpiryWarningService.class);
    private static final int BATCH_SIZE = 50;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC);

    private final AccountService accountService;
    private final SocialAccountRepository accounts;
    private final WebhookNotifier notifier;
    private final Clock clock;

    ExpiryWarningService(AccountService accountService, SocialAccountRepository accounts, WebhookNotifier notifier,
            Clock clock) {
        this.accountService = accountService;
        this.accounts = accounts;
        this.notifier = notifier;
        this.clock = clock;
    }

    public void warnOfExpiringConnections() {
        int page = 0;
        List<AccountHealth> batch;
        do {
            batch = accountService.expiryAcrossOwners(new PageRequest(page, BATCH_SIZE));
            batch.stream()
                    .filter(health -> health.healthStatus() == AccountHealthStatus.EXPIRING_SOON)
                    .forEach(this::warnSafely);
            page++;
        } while (batch.size() == BATCH_SIZE);
    }

    private void warnSafely(AccountHealth health) {
        SocialAccount account = health.account();
        try {
            Instant expiresAt = health.connectionExpiresAt();
            if (accounts.expiryWarnedForAcrossOwners(account.id()).filter(expiresAt::equals).isPresent()) {
                return;
            }
            String network = NetworkClientSettings.slug(account.network());
            ConnectionExpiryPayload payload = new ConnectionExpiryPayload(EVENT_NAME,
                    "Ahem: the connection of " + account.handle() + " on " + network + " expires on "
                            + DAY.format(expiresAt) + ". Reconnect it on the Accounts page.",
                    account.id().toString(), account.network().name(), account.handle(), expiresAt, clock.instant());
            if (notifier.notifyOwner(account.ownerId(), EVENT_NAME, payload)) {
                accounts.markExpiryWarnedAcrossOwners(account.id(), expiresAt);
            }
        } catch (RuntimeException failure) {
            LOG.warnf("Expiry warning for account %s did not complete (%s)", account.id(),
                    failure.getClass().getSimpleName());
        }
    }
}
