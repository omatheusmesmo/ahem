package dev.omatheusmesmo.ahem.api;

import jakarta.validation.constraints.Min;

/**
 * Body of {@code PUT /api/v1/admin/users/{id}/limits}. It replaces what is set for the user: a missing value means
 * the instance default.
 */
public record UserLimitsRequest(
        @Min(0) Long mediaBytes,
        @Min(0) Integer accounts,
        @Min(0) Integer publicationsPerDay) {
}
