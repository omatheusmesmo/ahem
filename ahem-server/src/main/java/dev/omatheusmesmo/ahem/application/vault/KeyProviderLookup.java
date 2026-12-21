package dev.omatheusmesmo.ahem.application.vault;

import dev.omatheusmesmo.ahem.application.port.KeyProvider;

/**
 * Resolves a {@link KeyProvider} by its persisted {@link KeyProvider#providerId()} so rows
 * encrypted under another provider can still be read and migrated.
 */
@FunctionalInterface
public interface KeyProviderLookup {

    KeyProvider require(String providerId);

    static KeyProviderLookup single(KeyProvider provider) {
        return providerId -> {
            if (provider.providerId().equals(providerId)) {
                return provider;
            }
            throw new KeyProviderUnavailableException(providerId,
                    "Vault key provider '" + providerId + "' is not available in this instance");
        };
    }
}
