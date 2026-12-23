package dev.omatheusmesmo.ahem.api;

/**
 * Body of {@code POST /api/v1/admin/lockdown}.
 *
 * @param revokeApiKeys also revoke every API key except the one making the call, which cannot be undone
 */
public record LockdownRequest(boolean revokeApiKeys) {
}
