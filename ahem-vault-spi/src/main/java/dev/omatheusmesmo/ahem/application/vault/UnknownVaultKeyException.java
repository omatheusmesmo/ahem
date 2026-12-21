package dev.omatheusmesmo.ahem.application.vault;

/**
 * A credential is stored under a key version that is not in the configuration any more.
 */
public class UnknownVaultKeyException extends RuntimeException {

    private final int keyVersion;

    public UnknownVaultKeyException(int keyVersion) {
        super("Vault key version " + keyVersion + " is not configured, and credentials are still stored under it."
                + " Put ahem.vault.keys." + keyVersion + " back, restart and rotate before removing it.");
        this.keyVersion = keyVersion;
    }

    public int keyVersion() {
        return keyVersion;
    }
}
