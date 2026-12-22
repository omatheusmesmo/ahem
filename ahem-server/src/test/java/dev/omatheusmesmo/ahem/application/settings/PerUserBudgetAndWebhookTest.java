package dev.omatheusmesmo.ahem.application.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.network.x.XBudgetGuard;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.port.XReadCostRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;

@AcrossOwners
@QuarkusTest
class PerUserBudgetAndWebhookTest {

    @Inject
    UserSettingsService settings;

    @Inject
    XBudgetGuard budget;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    XReadCostRepository readCosts;

    @Inject
    Clock clock;

    @Test
    void theBudgetAndTheWebhookOfOneUserDoNotApplyToAnother() {
        UUID first = TestUsers.create("approver").id();
        UUID second = TestUsers.create("approver").id();

        settings.save(first, BigDecimal.ONE, "https://93.184.216.34/hook", "made-up-webhook-secret");

        Instant now = Instant.now();
        SocialAccount account = accounts.save(new SocialAccount(UUID.randomUUID(), first, Network.X,
                "x-budget-" + UUID.randomUUID(), "@budget", "Budget", AccountStatus.ACTIVE, now, now));
        readCosts.record(account.id(), UUID.randomUUID(), 1, new BigDecimal("0.75"), clock.instant());
        settings.save(second, BigDecimal.ONE, null, null);

        assertTrue(budget.budgetExceededReasonForRead(first, new BigDecimal("0.50")).isPresent());
        assertTrue(budget.budgetExceededReasonForRead(second, new BigDecimal("0.50")).isEmpty());
        assertTrue(budget.budgetExceededReasonForRead(first, BigDecimal.TWO).isPresent());
        assertEquals("made-up-webhook-secret", settings.webhook(first).orElseThrow().secret().reveal());
        assertEquals("https://93.184.216.34/hook", settings.webhook(first).orElseThrow().url().toString());
        assertTrue(settings.webhook(second).isEmpty());
        assertEquals(0, settings.countNeedingReencryption(null));
    }
}
