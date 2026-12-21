package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A single-use recovery code belonging to an {@link AppUser}. Only the Argon2id hash is stored.
 */
public record RecoveryCode(UUID id, UUID userId, String codeHash, Instant usedAt, Instant createdAt) {

    public RecoveryCode {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(codeHash, "codeHash");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    public boolean isUsed() {
        return usedAt != null;
    }

    public RecoveryCode markUsed(Instant now) {
        return isUsed() ? this : new RecoveryCode(id, userId, codeHash, now, createdAt);
    }
}
