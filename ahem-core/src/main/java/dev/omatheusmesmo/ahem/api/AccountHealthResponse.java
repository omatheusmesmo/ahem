package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Credential expiry and health view of a connected social account.
 *
 * @param healthStatus one of {@code HEALTHY}, {@code EXPIRING_SOON}, {@code EXPIRED}, {@code NEEDS_REAUTH} or
 *        {@code REFRESH_FAILING}
 * @param reauthRequiredBy deadline by which the user must re-authorize the account, when known
 * @param publishingQuotaUsed posts published in the network quota window, when the network reports one
 * @param publishingQuotaLimit posts allowed in that window, when the network reports one
 * @param permissionHint operator note such as Meta's 28 day unused-permission rule, when it applies
 */
public record AccountHealthResponse(
        UUID accountId,
        String network,
        String handle,
        String status,
        String healthStatus,
        Instant accessTokenExpiresAt,
        Instant refreshTokenExpiresAt,
        Instant reauthRequiredBy,
        Integer publishingQuotaUsed,
        Integer publishingQuotaLimit,
        String permissionHint) {
}
