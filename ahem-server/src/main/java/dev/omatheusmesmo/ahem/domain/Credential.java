package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * A credential of a connected account, as read from the vault.
 *
 * @param expiresAt when the network stops accepting it, absent when it does not expire or the
 *        network did not say
 */
public record Credential(Secret secret, Instant expiresAt) {

    public Credential {
        Objects.requireNonNull(secret, "secret");
    }
}
