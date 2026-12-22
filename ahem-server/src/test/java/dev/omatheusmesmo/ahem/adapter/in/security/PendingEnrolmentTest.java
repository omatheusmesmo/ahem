package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec.PendingEnrolment;

class PendingEnrolmentTest {

    private static final UUID USER = UUID.fromString("0d6c7f4e-2a0b-4c1d-8e9f-3b5a6c7d8e9f");
    private static final Instant EXPIRES = Instant.parse("2026-12-21T10:10:00Z");

    @Test
    void stringFormNeverCarriesTheTotpSecret() {
        String printed = pending(new byte[] { 101, 102, 103, 104 }).toString();

        assertFalse(printed.contains("101"), printed);
        assertTrue(printed.contains("secret=***"), printed);
        assertTrue(printed.contains(USER.toString()), printed);
    }

    @Test
    void enrolmentsCompareTheSecretByContent() {
        PendingEnrolment first = pending(new byte[] { 101, 102, 103, 104 });

        assertEquals(first, pending(new byte[] { 101, 102, 103, 104 }));
        assertEquals(first.hashCode(), pending(new byte[] { 101, 102, 103, 104 }).hashCode());
        assertNotEquals(first, pending(new byte[] { 101, 102, 103, 105 }));
    }

    private static PendingEnrolment pending(byte[] secret) {
        return new PendingEnrolment(USER, EXPIRES, secret, 7);
    }
}
