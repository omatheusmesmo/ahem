package dev.omatheusmesmo.ahem.api;

import java.util.UUID;

/**
 * How much a user uses of their limits, from {@code /api/v1/admin/users/usage}: counts and bytes, no content.
 *
 * @param publicationsToday publications scheduled or published on the current UTC day
 */
public record UserUsageResponse(
        UUID userId,
        long mediaBytes,
        long mediaBytesLimit,
        long accounts,
        int accountsLimit,
        long publicationsToday,
        int publicationsPerDayLimit) {
}
