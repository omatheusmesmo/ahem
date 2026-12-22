package dev.omatheusmesmo.ahem.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class LockdownTest {

    private static final Instant ENTERED = Instant.parse("2026-12-21T10:00:00Z");
    private static final Instant LIFTED = ENTERED.plus(Duration.ofHours(2));
    private static final Instant BEFORE = ENTERED.minus(Duration.ofDays(1));
    private static final Instant AFTER = LIFTED.plus(Duration.ofMinutes(1));

    @Test
    void blocksEverythingWhileActive() {
        Lockdown active = Lockdown.never().entered(ENTERED, "admin");

        assertTrue(active.blocks(publication(AFTER, AFTER)));
    }

    @Test
    void enteringAgainKeepsTheStart() {
        Lockdown again = Lockdown.never().entered(ENTERED, "admin").entered(LIFTED, "other");

        assertEquals(ENTERED, again.enteredAt());
        assertEquals("admin", again.enteredBy());
    }

    @Test
    void afterLiftingOnlyANewerApprovalOrSlotGoesOut() {
        Lockdown lifted = Lockdown.never().entered(ENTERED, "admin").lifted(LIFTED, "admin");

        assertTrue(lifted.blocks(publication(BEFORE, ENTERED.plusSeconds(60))));
        assertTrue(lifted.blocks(publication(ENTERED.plusSeconds(60), BEFORE)));
        assertTrue(lifted.blocks(publication(null, LIFTED)));
        assertFalse(lifted.blocks(publication(BEFORE, AFTER)));
        assertFalse(lifted.blocks(publication(AFTER, BEFORE)));
    }

    @Test
    void aSecondLockDownKeepsHoldingWhatTheFirstHeld() {
        Lockdown second = Lockdown.never().entered(ENTERED, "admin").lifted(LIFTED, "admin").entered(AFTER, "admin");

        assertEquals(LIFTED, second.liftedAt());
    }

    @Test
    void thereIsNothingToLiftWithoutALockDown() {
        assertThrows(DomainException.class, () -> Lockdown.never().lifted(LIFTED, "admin"));
    }

    private static Publication publication(Instant approvedAt, Instant scheduledAt) {
        return new Publication(UUID.randomUUID(), UUID.randomUUID(), null, UUID.randomUUID(), Network.X,
                PublicationFormat.X_THREAD,
                PublicationStatus.APPROVED, scheduledAt, approvedAt, null, null, null, null, false, null, List.of(),
                0L, BEFORE, BEFORE);
    }
}
