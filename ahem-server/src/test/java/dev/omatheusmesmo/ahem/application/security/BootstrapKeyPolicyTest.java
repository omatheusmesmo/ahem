package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.ApiKey;
import dev.omatheusmesmo.ahem.domain.Role;

class BootstrapKeyPolicyTest {

    private static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");

    @Test
    void bootstrapKeyAloneIsNotAWarning() {
        assertFalse(lingers(key(ApiKeyService.BOOTSTRAP_KEY_NAME, null, null)));
    }

    @Test
    void activeBootstrapKeyNextToAnotherActiveKeyIsAWarning() {
        assertTrue(lingers(key(ApiKeyService.BOOTSTRAP_KEY_NAME, null, null), key("ci", null, null)));
    }

    @Test
    void revokedBootstrapKeyIsNotAWarning() {
        assertFalse(lingers(key(ApiKeyService.BOOTSTRAP_KEY_NAME, null, NOW.minusSeconds(60)), key("ci", null, null)));
    }

    @Test
    void expiredBootstrapKeyIsNotAWarning() {
        assertFalse(lingers(key(ApiKeyService.BOOTSTRAP_KEY_NAME, NOW.minusSeconds(1), null), key("ci", null, null)));
    }

    @Test
    void revokedOrExpiredOtherKeysDoNotCount() {
        assertFalse(lingers(key(ApiKeyService.BOOTSTRAP_KEY_NAME, null, null), key("old", null, NOW.minusSeconds(5))));
        assertFalse(lingers(key(ApiKeyService.BOOTSTRAP_KEY_NAME, null, null), key("gone", NOW.minusSeconds(5), null)));
    }

    private static boolean lingers(ApiKey... keys) {
        BootstrapKeyPolicy policy = new BootstrapKeyPolicy(NOW);
        for (ApiKey key : keys) {
            policy.observe(key);
        }
        return policy.lingers();
    }

    private static ApiKey key(String name, Instant expiresAt, Instant revokedAt) {
        return new ApiKey(UUID.randomUUID(), UUID.randomUUID(), name, "hash-" + name, "ahm_" + name, Set.of(Role.ADMIN),
                NOW.minusSeconds(3600),
                null, expiresAt, revokedAt);
    }
}
