package dev.omatheusmesmo.ahem.application.vault;

import java.util.Map;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.vault")
public interface VaultConfig {

    /**
     * Active key provider identifier: {@code config} (default, built into {@code ahem-server}) or
     * {@code vault-transit} (compiled in with {@code -Dahem.vault.transit.enabled=true}).
     */
    @WithDefault("config")
    String provider();

    /**
     * Encryption keys by version: {@code ahem.vault.keys.1}, {@code ahem.vault.keys.2} and so on, or
     * the environment variables {@code AHEM_VAULT_KEYS_1}, {@code AHEM_VAULT_KEYS_2}. Each is 32
     * random bytes in base64. A version number is never reused for another key. A version set to an
     * empty value counts as absent.
     */
    Map<String, Optional<String>> keys();

    /**
     * Version of the key that encrypts what is written from now on.
     */
    @WithDefault("1")
    int activeKeyVersion();
}
