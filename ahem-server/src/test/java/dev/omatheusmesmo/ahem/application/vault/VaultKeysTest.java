package dev.omatheusmesmo.ahem.application.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class VaultKeysTest {

    private static final String KEY = base64(32);

    @Test
    void activeKeyAndOlderKeysAreAvailable() {
        VaultKeys keys = new VaultKeys(Map.of("1", KEY, "2", base64(32)), 2);

        assertEquals(2, keys.activeVersion());
        assertNotNull(keys.active());
        assertNotNull(keys.key(1));
    }

    @Test
    void missingActiveKeyStopsTheStartupAndSaysWhichVariableToSet() {
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> new VaultKeys(Map.of("1", KEY), 2));

        assertTrue(refused.getMessage().contains("ahem.vault.keys.2"));
        assertTrue(refused.getMessage().contains("ahem.vault.active-key-version=2"));
    }

    @Test
    void noKeyAtAllStopsTheStartup() {
        assertThrows(IllegalStateException.class, () -> new VaultKeys(Map.of(), 1));
    }

    @Test
    void emptyEntryCountsAsAbsent() {
        Map<String, String> configured = new HashMap<>();
        configured.put("1", KEY);
        configured.put("2", " ");

        VaultKeys keys = new VaultKeys(configured, 1);

        assertThrows(UnknownVaultKeyException.class, () -> keys.key(2));
    }

    @Test
    void keyOfTheWrongLengthStopsTheStartupWithoutBeingQuoted() {
        String aes128 = base64(16);

        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> new VaultKeys(Map.of("1", aes128), 1));

        assertTrue(refused.getMessage().contains("16 bytes"));
        assertFalse(refused.getMessage().contains(aes128));
    }

    @Test
    void wrongOldKeyStopsTheStartupToo() {
        assertThrows(IllegalStateException.class, () -> new VaultKeys(Map.of("1", base64(31), "2", KEY), 2));
    }

    @Test
    void keyThatIsNotBase64StopsTheStartupWithoutBeingQuoted() {
        String pasted = "not base64: p@ssw0rd!";

        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> new VaultKeys(Map.of("1", pasted), 1));

        assertTrue(refused.getMessage().contains("ahem.vault.keys.1"));
        assertFalse(refused.getMessage().contains(pasted));
    }

    @Test
    void keyVersionMustBeAPositiveNumber() {
        assertThrows(IllegalStateException.class, () -> new VaultKeys(Map.of("primary", KEY), 1));
        assertThrows(IllegalStateException.class, () -> new VaultKeys(Map.of("0", KEY, "1", KEY), 1));
    }

    @Test
    void keyVersionMissingFromTheConfigurationIsNamedInTheError() {
        VaultKeys keys = new VaultKeys(Map.of("2", KEY), 2);

        UnknownVaultKeyException unknown = assertThrows(UnknownVaultKeyException.class, () -> keys.key(1));

        assertEquals(1, unknown.keyVersion());
        assertTrue(unknown.getMessage().contains("ahem.vault.keys.1"));
    }

    private static String base64(int bytes) {
        byte[] material = new byte[bytes];
        for (int i = 0; i < bytes; i++) {
            material[i] = (byte) (i * 7 + bytes);
        }
        return Base64.getEncoder().encodeToString(material);
    }
}
