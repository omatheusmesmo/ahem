package dev.omatheusmesmo.ahem.application.vault;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.CredentialKind;

/**
 * A credential as it is stored: the ciphertext with its authentication tag, the nonce it was
 * encrypted with and the version of the key that opens it.
 */
public record EncryptedCredential(
        UUID id,
        UUID accountId,
        CredentialKind kind,
        byte[] ciphertext,
        byte[] nonce,
        int keyVersion,
        Instant expiresAt,
        Instant createdAt,
        Instant updatedAt) {

    public EncryptedCredential {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(ciphertext, "ciphertext");
        Objects.requireNonNull(nonce, "nonce");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }
}
