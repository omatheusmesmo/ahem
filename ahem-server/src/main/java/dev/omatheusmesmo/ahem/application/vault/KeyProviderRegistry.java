package dev.omatheusmesmo.ahem.application.vault;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;

import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.application.port.RegisteredKeyProvider;
import io.quarkus.arc.All;
import io.quarkus.runtime.StartupEvent;

/**
 * Discovers all installed {@link KeyProvider} beans, validates {@code ahem.vault.provider} at
 * startup, and exposes both the active provider and lookup by provider id for cross-provider reads
 * and migrations.
 */
@ApplicationScoped
public class KeyProviderRegistry implements KeyProviderLookup {

    private final Map<String, KeyProvider> providers;
    private final KeyProvider active;

    @Inject
    public KeyProviderRegistry(@All @RegisteredKeyProvider List<KeyProvider> installed, VaultConfig config) {
        this(installed, config.provider());
    }

    public KeyProviderRegistry(List<KeyProvider> installed, String activeProviderId) {
        Map<String, KeyProvider> byId = new LinkedHashMap<>();
        for (KeyProvider provider : installed) {
            KeyProvider previous = byId.put(provider.providerId(), provider);
            if (previous != null) {
                throw new IllegalStateException(
                        "Duplicate vault key provider registered for id: " + provider.providerId());
            }
        }
        String requested = activeProviderId == null || activeProviderId.isBlank()
                ? ConfigKeyProvider.PROVIDER_ID
                : activeProviderId.strip();
        KeyProvider selected = byId.get(requested);
        if (selected == null) {
            String hint = "vault-transit".equals(requested)
                    ? " Build ahem-server with -Dahem.vault.transit.enabled=true to include the Vault Transit provider."
                    : " Installed providers: " + String.join(", ", byId.keySet()) + ".";
            throw new IllegalStateException("Unknown vault key provider '" + requested + "' (ahem.vault.provider)."
                    + hint);
        }
        this.providers = Map.copyOf(byId);
        this.active = selected;
    }

    void onStart(@Observes StartupEvent started) {
    }

    @Produces
    @Dependent
    public KeyProvider active() {
        return active;
    }

    public Optional<KeyProvider> find(String providerId) {
        return Optional.ofNullable(providers.get(providerId));
    }

    @Override
    public KeyProvider require(String providerId) {
        String id = providerId == null || providerId.isBlank() ? ConfigKeyProvider.PROVIDER_ID : providerId;
        KeyProvider provider = providers.get(id);
        if (provider == null) {
            throw new KeyProviderUnavailableException(id,
                    "Vault key provider '" + id + "' is not installed in this build");
        }
        if (!provider.isConfigured()) {
            throw new KeyProviderUnavailableException(id,
                    "Vault key provider '" + id + "' is not configured; keep its configuration until migration completes");
        }
        return provider;
    }
}
