package dev.omatheusmesmo.ahem.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

class MigrationCredentialsGuardTest {

    @Test
    void acceptsBothOrNeither() {
        assertDoesNotThrow(() -> MigrationCredentialsGuard.verify(Optional.empty(), Optional.empty()));
        assertDoesNotThrow(() -> MigrationCredentialsGuard.verify(Optional.of("owner"), Optional.of("secret")));
    }

    @Test
    void refusesOneWithoutTheOtherWithoutEchoingIt() {
        IllegalStateException userOnly = assertThrows(IllegalStateException.class,
                () -> MigrationCredentialsGuard.verify(Optional.of("the-owner"), Optional.empty()));
        IllegalStateException passwordOnly = assertThrows(IllegalStateException.class,
                () -> MigrationCredentialsGuard.verify(Optional.empty(), Optional.of("the-secret")));

        assertTrue(userOnly.getMessage().contains("AHEM_DB_MIGRATION_PASSWORD"));
        assertTrue(!userOnly.getMessage().contains("the-owner") && !passwordOnly.getMessage().contains("the-secret"));
    }
}
