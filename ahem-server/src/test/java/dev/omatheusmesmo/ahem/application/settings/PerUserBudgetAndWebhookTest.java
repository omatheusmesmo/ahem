package dev.omatheusmesmo.ahem.application.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.network.x.XBudgetGuard;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class PerUserBudgetAndWebhookTest {

    @Inject
    UserSettingsService settings;

    @Inject
    XBudgetGuard budget;

    @Test
    void theBudgetAndTheWebhookOfOneUserDoNotApplyToAnother() {
        UUID first = TestUsers.create("approver").id();
        UUID second = TestUsers.create("approver").id();

        settings.save(first, BigDecimal.ONE, "https://93.184.216.34/hook", "made-up-webhook-secret");

        assertTrue(budget.budgetExceededReasonForRead(first, BigDecimal.TWO).isPresent());
        assertTrue(budget.budgetExceededReasonForRead(second, BigDecimal.TWO).isEmpty());
        assertEquals("made-up-webhook-secret", settings.webhook(first).orElseThrow().secret().reveal());
        assertEquals("https://93.184.216.34/hook", settings.webhook(first).orElseThrow().url().toString());
        assertTrue(settings.webhook(second).isEmpty());
        assertEquals(0, settings.countNeedingReencryption(null));
    }
}
