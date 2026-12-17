package dev.omatheusmesmo.ahem.application.vault;

/**
 * The outcome of a key rotation.
 *
 * @param activeKeyVersion the key every credential is stored under now
 * @param reencrypted how many credentials were moved to it
 */
public record VaultRotation(int activeKeyVersion, int reencrypted) {
}
