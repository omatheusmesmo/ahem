package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

/**
 * An invitation as listed by {@code GET /api/v1/admin/invitations}. The token is never returned again.
 *
 * @param state {@code PENDING}, {@code ACCEPTED}, {@code REVOKED} or {@code EXPIRED}
 */
public record InvitationResponse(
        UUID id,
        String email,
        String role,
        String state,
        Instant createdAt,
        Instant expiresAt,
        Instant acceptedAt,
        Instant revokedAt) {
}
