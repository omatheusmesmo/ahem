package dev.omatheusmesmo.ahem.application.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Base64;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;

/**
 * The vault keys as a container receives them: environment variables, with the unused versions
 * present and empty, the way Compose passes them.
 */
class VaultConfigTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
    private static final int ENVIRONMENT_ORDINAL = 300;

    @Test
    void keysAreReadFromEnvironmentVariablesAndEmptyVersionsAreIgnored() {
        VaultKeys keys = new VaultKeys(fromEnvironment(Map.of(
                "AHEM_VAULT_KEYS_1", KEY,
                "AHEM_VAULT_KEYS_2", KEY,
                "AHEM_VAULT_KEYS_3", "",
                "AHEM_VAULT_ACTIVE_KEY_VERSION", "2")));

        assertEquals(2, keys.activeVersion());
        assertNotNull(keys.key(1));
        assertThrows(UnknownVaultKeyException.class, () -> keys.key(3));
    }

    @Test
    void firstVersionIsActiveUnlessAnotherIsNamed() {
        VaultKeys keys = new VaultKeys(fromEnvironment(Map.of("AHEM_VAULT_KEYS_1", KEY, "AHEM_VAULT_KEYS_2", "")));

        assertEquals(1, keys.activeVersion());
    }

    @Test
    void emptyActiveKeyIsReportedAsMissing() {
        VaultConfig config = fromEnvironment(Map.of("AHEM_VAULT_KEYS_1", ""));

        assertThrows(IllegalStateException.class, () -> new VaultKeys(config));
    }

    private static VaultConfig fromEnvironment(Map<String, String> variables) {
        return new SmallRyeConfigBuilder()
                .withMapping(VaultConfig.class)
                .withSources(new EnvConfigSource(variables, ENVIRONMENT_ORDINAL))
                .build()
                .getConfigMapping(VaultConfig.class);
    }
}
