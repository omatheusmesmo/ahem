package dev.omatheusmesmo.ahem.application.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitConfig;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitKeyProvider;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Ensures the Vault Transit key provider is installed only in a build with
 * {@code ahem.vault.transit.enabled=true}.
 */
@QuarkusTest
class VaultKeyProviderIsolationTest {

    @Inject
    KeyProviderRegistry registry;

    @Inject
    VaultTransitConfig config;

    @Test
    void vaultTransitProviderMatchesTheBuildSwitch() {
        assertEquals(config.enabled(), registry.find(VaultTransitKeyProvider.PROVIDER_ID).isPresent());
    }
}
