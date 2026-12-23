package dev.omatheusmesmo.ahem.application.retention;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class RetentionConfigValidationTest {

    @Test
    void acceptsTheDefaults() {
        assertDoesNotThrow(() -> RetentionService.verify(config(Duration.ofDays(180), 500, 500)));
    }

    @Test
    void refusesAnAuditRetentionBelowThirtyDaysAndNamesTheKey() {
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> RetentionService.verify(config(Duration.ofDays(29), 500, 500)));

        assertTrue(refused.getMessage().contains("ahem.retention.audit-events"));
        assertTrue(refused.getMessage().contains("AHEM_RETENTION_AUDIT_EVENTS"));
    }

    @Test
    void refusesAnUnboundedBatchAndACapThatForbidsEveryRegistration() {
        IllegalStateException batch = assertThrows(IllegalStateException.class,
                () -> RetentionService.verify(config(Duration.ofDays(180), 5001, 500)));
        IllegalStateException cap = assertThrows(IllegalStateException.class,
                () -> RetentionService.verify(config(Duration.ofDays(180), 500, 0)));

        assertTrue(batch.getMessage().contains("ahem.retention.batch-size"));
        assertTrue(cap.getMessage().contains("ahem.retention.max-unused-clients"));
    }

    private static RetentionConfig config(Duration auditEvents, int batchSize, int maxUnusedClients) {
        return new RetentionConfig() {
            @Override
            public Duration mediaPublished() {
                return Duration.ofDays(7);
            }

            @Override
            public Duration mediaUnused() {
                return Duration.ofDays(30);
            }

            @Override
            public Duration interval() {
                return Duration.ofHours(1);
            }

            @Override
            public int batchSize() {
                return batchSize;
            }

            @Override
            public Duration auditEvents() {
                return auditEvents;
            }

            @Override
            public Duration unusedClientAge() {
                return Duration.ofHours(24);
            }

            @Override
            public Duration expiredGrace() {
                return Duration.ofDays(1);
            }

            @Override
            public Duration revokedGrants() {
                return Duration.ofDays(30);
            }

            @Override
            public Duration invitations() {
                return Duration.ofDays(30);
            }

            @Override
            public int maxUnusedClients() {
                return maxUnusedClients;
            }
        };
    }
}
