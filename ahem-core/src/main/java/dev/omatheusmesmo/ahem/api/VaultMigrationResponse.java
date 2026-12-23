package dev.omatheusmesmo.ahem.api;

/**
 * The outcome of {@code POST /api/v1/admin/vault/migrate}.
 *
 * @param targetProvider the active vault key provider rows were migrated to
 * @param targetKeyVersion the active key version on the target provider
 * @param credentialsMigrated how many OAuth credential rows were re-encrypted by this call
 * @param totpSecretsMigrated how many admin TOTP secrets were re-encrypted by this call
 * @param remaining how many rows still need migration (0 when complete)
 */
public record VaultMigrationResponse(
        String targetProvider,
        int targetKeyVersion,
        int credentialsMigrated,
        int totpSecretsMigrated,
        int remaining) {
}
