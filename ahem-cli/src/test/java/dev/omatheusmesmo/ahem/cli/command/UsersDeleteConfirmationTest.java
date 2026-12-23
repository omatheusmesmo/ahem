package dev.omatheusmesmo.ahem.cli.command;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UsersDeleteConfirmationTest {

    @Test
    void deletesOnlyWhenTheUserNameIsTyped() {
        assertTrue(UsersDeleteCommand.confirmed("bob", prompt -> " bob "));
        assertFalse(UsersDeleteCommand.confirmed("bob", prompt -> "Bob"));
        assertFalse(UsersDeleteCommand.confirmed("bob", prompt -> "y"));
        assertFalse(UsersDeleteCommand.confirmed("bob", prompt -> null));
    }
}
