package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WebSessionKeyGuardTest {

    @Test
    void unsetOrBlankKeyFallsBackToARandomKeyWithoutFailingStartup() {
        assertDoesNotThrow(() -> WebSessionKeyGuard.verify(null));
        assertDoesNotThrow(() -> WebSessionKeyGuard.verify("   "));
    }

    @Test
    void keyOfTheMinimumLengthIsAccepted() {
        assertDoesNotThrow(() -> WebSessionKeyGuard.verify("a".repeat(32)));
    }

    @Test
    void shortKeyFailsStartupAndNamesTheKeyWithoutEchoingIt() {
        String shortKey = "s3cr3ts3cr3ts3cr3ts3cr3ts3cr3tx";
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> WebSessionKeyGuard.verify(shortKey));
        assertTrue(failure.getMessage().contains("quarkus.http.auth.session.encryption-key"));
        assertTrue(failure.getMessage().contains("32"));
        assertFalse(failure.getMessage().contains(shortKey));
    }

    @Test
    void surroundingWhitespaceDoesNotCountTowardsTheMinimum() {
        assertThrows(IllegalStateException.class, () -> WebSessionKeyGuard.verify("   " + "b".repeat(20) + "   "));
    }
}
