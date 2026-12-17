package dev.omatheusmesmo.ahem.api;

/**
 * The outcome of {@code POST /api/v1/admin/vault/rotate}.
 *
 * @param activeKeyVersion the vault key every credential is stored under now
 * @param reencrypted how many credentials were moved to it by this call
 */
public record VaultRotationResponse(int activeKeyVersion, int reencrypted) {
}
