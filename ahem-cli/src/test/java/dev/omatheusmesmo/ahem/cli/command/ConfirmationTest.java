package dev.omatheusmesmo.ahem.cli.command;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ConfirmationTest {

    @Test
    void onlyAYesConfirms() {
        assertTrue(Confirmation.accepted(" Y "));
        assertTrue(Confirmation.accepted("yes"));
        assertFalse(Confirmation.accepted(""));
        assertFalse(Confirmation.accepted("no"));
        assertFalse(Confirmation.accepted(null));
    }
}
