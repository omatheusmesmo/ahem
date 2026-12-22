package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A single-use offer of an account to one e-mail address with a chosen role ceiling. Only the SHA-256 of the
 * token is kept.
 */
public record Invitation(
        UUID id,
        String email,
        Role roleCeiling,
        String tokenHash,
        UUID createdBy,
        Instant createdAt,
        Instant expiresAt,
        Instant acceptedAt,
        UUID acceptedUserId,
        Instant revokedAt) {

    public Invitation {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(email, "email");
        Objects.requireNonNull(roleCeiling, "roleCeiling");
        Objects.requireNonNull(tokenHash, "tokenHash");
        Objects.requireNonNull(createdBy, "createdBy");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
        if (roleCeiling == Role.ADMIN) {
            throw new DomainException("A role ceiling is reader, editor or approver");
        }
    }

    public State state(Instant now) {
        if (acceptedAt != null) {
            return State.ACCEPTED;
        }
        if (revokedAt != null) {
            return State.REVOKED;
        }
        return expiresAt.isAfter(now) ? State.PENDING : State.EXPIRED;
    }

    public enum State {
        PENDING,
        ACCEPTED,
        REVOKED,
        EXPIRED
    }
}
