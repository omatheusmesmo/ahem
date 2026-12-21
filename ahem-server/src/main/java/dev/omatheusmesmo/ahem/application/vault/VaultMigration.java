package dev.omatheusmesmo.ahem.application.vault;

/**
 * The outcome of a resumable vault migration to the active key provider.
 */
public record VaultMigration(
        String targetProvider,
        int targetKeyVersion,
        int credentialsMigrated,
        int totpSecretsMigrated,
        int remaining) {
}
