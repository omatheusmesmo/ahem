package dev.omatheusmesmo.ahem.application.retention;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logging.Logger;

import io.quarkus.runtime.StartupEvent;

/**
 * Removes the rows that have outlived their retention, in bounded batches. A run stops after
 * {@value #MAX_BATCHES_PER_RULE} batches of one rule and leaves the rest to the next run.
 */
@ApplicationScoped
public class RetentionService {

    static final int MAX_BATCHES_PER_RULE = 20;
    static final int MAX_BATCH_SIZE = 5000;

    private static final Logger LOG = Logger.getLogger(RetentionService.class);
    private static final Duration MINIMUM_INTERVAL = Duration.ofMinutes(1);
    private static final Duration MINIMUM_AUDIT_RETENTION = Duration.ofDays(30);
    private static final Duration MINIMUM_UNUSED_CLIENT_AGE = Duration.ofHours(1);
    private static final Duration MINIMUM_EXPIRED_GRACE = Duration.ofHours(1);
    private static final Duration MINIMUM_REVOKED_GRANT_RETENTION = Duration.ofDays(1);
    private static final Duration MINIMUM_MEDIA_RETENTION = Duration.ofHours(1);

    private final RetentionBatch batch;
    private final RetentionConfig config;
    private final Clock clock;

    public RetentionService(RetentionBatch batch, RetentionConfig config, Clock clock) {
        this.batch = batch;
        this.config = config;
        this.clock = clock;
    }

    void onStart(@Observes StartupEvent started) {
        verify(config);
    }

    public void purge() {
        Instant now = clock.instant();
        for (RetentionRule rule : RetentionRule.values()) {
            try {
                purge(rule, now.minus(retention(rule)), now);
            } catch (RuntimeException failure) {
                LOG.warnf(failure, "Retention cleanup of %s failed; the next run tries again", rule.label());
            }
        }
    }

    private void purge(RetentionRule rule, Instant cutoff, Instant now) {
        int limit = config.batchSize();
        for (int round = 0; round < MAX_BATCHES_PER_RULE; round++) {
            if (batch.purge(rule, cutoff, now, limit) < limit) {
                return;
            }
        }
    }

    private Duration retention(RetentionRule rule) {
        return switch (rule) {
            case AUDIT_EVENTS -> config.auditEvents();
            case AUTHORIZATION_CODES, DEVICE_AUTHORIZATIONS, TOKENS, PENDING_AUTHORIZATIONS, WEB_SESSIONS,
                    PASSKEY_CEREMONIES ->
                config.expiredGrace();
            case REVOKED_GRANT_TOKENS, REVOKED_GRANTS, LAPSED_GRANTS -> config.revokedGrants();
            case UNUSED_CLIENTS -> config.unusedClientAge();
            case INVITATIONS -> config.invitations();
        };
    }

    static void verify(RetentionConfig config) {
        atLeast("interval", config.interval(), MINIMUM_INTERVAL);
        atLeast("audit-events", config.auditEvents(), MINIMUM_AUDIT_RETENTION);
        atLeast("unused-client-age", config.unusedClientAge(), MINIMUM_UNUSED_CLIENT_AGE);
        atLeast("expired-grace", config.expiredGrace(), MINIMUM_EXPIRED_GRACE);
        atLeast("revoked-grants", config.revokedGrants(), MINIMUM_REVOKED_GRANT_RETENTION);
        atLeast("invitations", config.invitations(), MINIMUM_REVOKED_GRANT_RETENTION);
        offOrAtLeast("media-published", config.mediaPublished(), MINIMUM_MEDIA_RETENTION);
        offOrAtLeast("media-unused", config.mediaUnused(), MINIMUM_MEDIA_RETENTION);
        if (config.batchSize() < 1 || config.batchSize() > MAX_BATCH_SIZE) {
            throw invalid("batch-size", "is " + config.batchSize() + ". Set it between 1 and " + MAX_BATCH_SIZE);
        }
        if (config.maxUnusedClients() < 1) {
            throw invalid("max-unused-clients", "is " + config.maxUnusedClients() + ". Set it to 1 or more");
        }
    }

    private static void offOrAtLeast(String key, Duration value, Duration minimum) {
        if (!value.isZero()) {
            atLeast(key, value, minimum);
        }
    }

    private static void atLeast(String key, Duration value, Duration minimum) {
        if (value.compareTo(minimum) < 0) {
            throw invalid(key, "is " + value + ", shorter than the minimum of " + minimum + ". Raise it");
        }
    }

    private static IllegalStateException invalid(String key, String problem) {
        String variable = "AHEM_RETENTION_" + key.toUpperCase(Locale.ROOT).replace('-', '_');
        return new IllegalStateException("ahem.retention." + key + " (" + variable + ") " + problem
                + ", or remove it to use the default.");
    }
}
