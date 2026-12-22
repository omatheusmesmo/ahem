package dev.omatheusmesmo.ahem.application.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PasswordPolicyProducerTest {

    @Test
    void configuredMinimumBecomesThePolicy() {
        PasswordPolicyConfig config = () -> 24;

        assertEquals(24, new PasswordPolicyProducer(config).policy().minLength());
    }

    @Test
    void startupRefusesAMinimumBelowTwentyAndNamesTheKeyWithoutTheValue() {
        PasswordPolicyProducer producer = new PasswordPolicyProducer(() -> 19);

        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> producer.onStart(null));

        assertTrue(refused.getMessage().startsWith("ahem.security.password.min-length"), refused.getMessage());
        assertFalse(refused.getMessage().contains("19"), refused.getMessage());
    }

    @Test
    void startupRefusesAMinimumAboveTheMaximumLength() {
        PasswordPolicyProducer producer = new PasswordPolicyProducer(() -> 129);

        assertThrows(IllegalStateException.class, () -> producer.onStart(null));
    }
}
