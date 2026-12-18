package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * A credential of a connected account, as read from the vault.
 *
 * @param expiresAt when the network stops accepting it, absent when it does not expire or the
 *        network did not say
 * @param updatedAt when the vault last stored this credential, absent for a value that was not read
 *        from the vault. Instagram uses it as the token age: a long-lived token cannot be refreshed
 *        during its first 24 hours.
 */
public record Credential(Secret secret, Instant expiresAt, Instant updatedAt) {

    public Credential {
        Objects.requireNonNull(secret, "secret");
    }

    public Credential(Secret secret, Instant expiresAt) {
        this(secret, expiresAt, null);
    }
}
