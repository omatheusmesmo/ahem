package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

/**
 * A user as an instance administrator sees them, from {@code /api/v1/admin/users}.
 *
 * @param instanceRole {@code USER} or {@code INSTANCE_ADMIN}
 * @param roleCeiling strongest content role the user's credentials can have: {@code reader}, {@code editor} or
 *        {@code approver}
 * @param status {@code ACTIVE}, {@code DISABLED} or {@code DELETING}
 */
public record UserResponse(
        UUID id,
        String username,
        String displayName,
        String email,
        String instanceRole,
        String roleCeiling,
        String status,
        Instant createdAt,
        Instant disabledAt) {
}
