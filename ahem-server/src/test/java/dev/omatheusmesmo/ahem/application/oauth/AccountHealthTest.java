package dev.omatheusmesmo.ahem.application.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

class AccountHealthTest {

    private static final Instant NOW = Instant.parse("2026-12-17T20:00:00Z");

    @Test
    void nonRefreshableAccountWarnsBeforeExpiryAndSetsReauthDeadline() {
        SocialAccount account = account(Network.INSTAGRAM, AccountStatus.ACTIVE);
        Instant accessExpiry = NOW.plus(Duration.ofDays(3));
        RefreshPolicy policy = RefreshPolicy.reauthOnly(Duration.ofDays(7));

        AccountHealth health = AccountService.computeHealth(account, true, accessExpiry, false, null, policy,
                Duration.ofDays(7), NOW);

        assertEquals(AccountHealthStatus.EXPIRING_SOON, health.healthStatus());
        assertEquals(accessExpiry, health.reauthRequiredBy());
    }

    @Test
    void refreshableAccountWithLongLivedRefreshTokenRemainsHealthy() {
        SocialAccount account = account(Network.X, AccountStatus.ACTIVE);
        Instant accessExpiry = NOW.plus(Duration.ofMinutes(15));
        Instant refreshExpiry = NOW.plus(Duration.ofDays(30));
        RefreshPolicy policy = RefreshPolicy.refreshable(Duration.ofMinutes(30));

        AccountHealth health = AccountService.computeHealth(account, true, accessExpiry, true, refreshExpiry, policy,
                Duration.ofDays(7), NOW);

        assertEquals(AccountHealthStatus.HEALTHY, health.healthStatus());
        assertEquals(refreshExpiry, health.reauthRequiredBy());
    }

    @Test
    void needsReauthAccountReportsNeedsReauthHealthStatus() {
        SocialAccount account = account(Network.X, AccountStatus.NEEDS_REAUTH);
        Instant accessExpiry = NOW.plus(Duration.ofMinutes(15));

        AccountHealth health = AccountService.computeHealth(account, true, accessExpiry, true, null,
                RefreshPolicy.refreshable(Duration.ofMinutes(30)), Duration.ofDays(7), NOW);

        assertEquals(AccountHealthStatus.NEEDS_REAUTH, health.healthStatus());
        assertEquals(accessExpiry, health.reauthRequiredBy());
    }

    @Test
    void refreshableAccountWithoutRefreshExpiryLeavesReauthDeadlineNull() {
        SocialAccount account = account(Network.X, AccountStatus.ACTIVE);

        AccountHealth health = AccountService.computeHealth(account, true, NOW.plus(Duration.ofHours(2)), true, null,
                RefreshPolicy.refreshable(Duration.ofMinutes(30)), Duration.ofDays(7), NOW);

        assertEquals(AccountHealthStatus.HEALTHY, health.healthStatus());
        assertNull(health.reauthRequiredBy());
    }

    @Test
    void aRefreshablePolicyWithoutARefreshTokenCannotRenewItself() {
        SocialAccount account = account(Network.LINKEDIN, AccountStatus.ACTIVE);
        Instant accessExpiry = NOW.plus(Duration.ofDays(3));

        AccountHealth health = AccountService.computeHealth(account, true, accessExpiry, false, null,
                RefreshPolicy.refreshable(Duration.ofMinutes(30)), Duration.ofDays(7), NOW);

        assertFalse(health.renewable());
        assertEquals(AccountHealthStatus.EXPIRING_SOON, health.healthStatus());
        assertEquals(accessExpiry, health.connectionExpiresAt());
    }

    @Test
    void aTokenRenewedShortlyBeforeItEndsNeedsTheUserOnlyOnceThatRenewalIsOverdue() {
        SocialAccount account = account(Network.INSTAGRAM, AccountStatus.ACTIVE);
        RefreshPolicy policy = RefreshPolicy.refreshable(Duration.ofDays(7), Duration.ofDays(14),
                Duration.ofHours(24));

        AccountHealth waiting = AccountService.computeHealth(account, true, NOW.plus(Duration.ofDays(10)), true,
                NOW.plus(Duration.ofDays(10)), policy, Duration.ofDays(14), NOW);
        AccountHealth overdue = AccountService.computeHealth(account, true, NOW.plus(Duration.ofDays(5)), true,
                NOW.plus(Duration.ofDays(5)), policy, Duration.ofDays(14), NOW);

        assertTrue(waiting.renewable());
        assertEquals(AccountHealthStatus.HEALTHY, waiting.healthStatus());
        assertEquals(AccountHealthStatus.EXPIRING_SOON, overdue.healthStatus());
    }

    private static SocialAccount account(Network network, AccountStatus status) {
        return new SocialAccount(UUID.randomUUID(), UUID.randomUUID(), network, "ext-1", "@matheus", "Matheus", status, NOW,
                NOW);
    }
}
