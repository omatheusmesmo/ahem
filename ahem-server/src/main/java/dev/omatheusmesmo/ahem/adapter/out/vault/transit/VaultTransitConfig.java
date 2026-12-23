package dev.omatheusmesmo.ahem.adapter.out.vault.transit;

import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.vault.transit")
public interface VaultTransitConfig {

    /**
     * Whether the provider is part of this build. Read at build time: changing it at run time has no effect.
     */
    @WithDefault("false")
    boolean enabled();

    /**
     * Base URL of the HashiCorp Vault or OpenBao server (for example {@code https://vault.internal:8200}).
     */
    Optional<String> url();

    /**
     * Mount path of the Transit secrets engine.
     */
    @WithDefault("transit")
    String mount();

    /**
     * Name of the Transit encryption key.
     */
    @WithDefault("ahem")
    String keyName();

    /**
     * Optional Vault namespace header ({@code X-Vault-Namespace}) for Vault Enterprise or OpenBao namespaces.
     */
    Optional<String> namespace();

    /**
     * Static Vault token ({@code X-Vault-Token}). Prefer AppRole ({@code role-id} and
     * {@code secret-id}) for production deployments.
     */
    Optional<String> token();

    /**
     * Mount path of the AppRole auth method.
     */
    @WithDefault("approle")
    String authMount();

    /**
     * AppRole role identifier.
     */
    Optional<String> roleId();

    /**
     * AppRole secret identifier.
     */
    Optional<String> secretId();

    /**
     * Set to {@code true} when the Transit key was created with {@code derived=true}, so the
     * per-row associated data is also sent as the Vault {@code context} parameter.
     */
    @WithDefault("false")
    boolean derived();
}
