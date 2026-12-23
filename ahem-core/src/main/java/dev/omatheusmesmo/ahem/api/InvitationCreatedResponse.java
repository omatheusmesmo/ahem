package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

/**
 * A new invitation.
 *
 * @param link the address the invited person opens; returned only here
 */
public record InvitationCreatedResponse(
        UUID id,
        String email,
        String role,
        Instant createdAt,
        Instant expiresAt,
        String link) {
}
