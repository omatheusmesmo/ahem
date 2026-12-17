package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Credential expiry and health view of a connected social account.
 *
 * @param healthStatus one of {@code HEALTHY}, {@code EXPIRING_SOON}, {@code EXPIRED}, or {@code NEEDS_REAUTH}
 * @param reauthRequiredBy deadline by which the user must re-authorize the account, when known
 */
public record AccountHealthResponse(
        UUID accountId,
        String network,
        String handle,
        String status,
        String healthStatus,
        Instant accessTokenExpiresAt,
        Instant refreshTokenExpiresAt,
        Instant reauthRequiredBy) {
}
