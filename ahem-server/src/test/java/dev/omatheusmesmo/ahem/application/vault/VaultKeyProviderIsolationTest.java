package dev.omatheusmesmo.ahem.application.vault;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Ensures the optional {@code ahem-vault-transit} module is absent from the default build and
 * present only when {@code -Pvault-transit} is active.
 */
class VaultKeyProviderIsolationTest {

    private static final String VAULT_TRANSIT_CLASS = "dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitKeyProvider";

    @Test
    void vaultTransitModuleMatchesBuildProfile() throws Exception {
        boolean transitEnabled = Boolean.getBoolean("ahem.vault.transit.enabled");
        if (transitEnabled) {
            assertNotNull(Class.forName(VAULT_TRANSIT_CLASS));
        } else {
            assertThrows(ClassNotFoundException.class, () -> Class.forName(VAULT_TRANSIT_CLASS));
        }
    }
}
