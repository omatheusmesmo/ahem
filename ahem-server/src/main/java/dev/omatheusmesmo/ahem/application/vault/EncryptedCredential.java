package dev.omatheusmesmo.ahem.application.vault;

import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.CredentialKind;

/**
 * A credential as it is stored: the provider that sealed it, the ciphertext with its authentication
 * tag, the nonce (empty for remote providers whose ciphertext embeds it), and the key version.
 */
public record EncryptedCredential(
        UUID id,
        UUID accountId,
        CredentialKind kind,
        String provider,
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
        provider = provider == null || provider.isBlank() ? ConfigKeyProvider.PROVIDER_ID : provider;
        Objects.requireNonNull(ciphertext, "ciphertext");
        Objects.requireNonNull(nonce, "nonce");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public EncryptedCredential(
            UUID id,
            UUID accountId,
            CredentialKind kind,
            byte[] ciphertext,
            byte[] nonce,
            int keyVersion,
            Instant expiresAt,
            Instant createdAt,
            Instant updatedAt) {
        this(id, accountId, kind, ConfigKeyProvider.PROVIDER_ID, ciphertext, nonce, keyVersion, expiresAt, createdAt,
                updatedAt);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof EncryptedCredential that
                && keyVersion == that.keyVersion
                && id.equals(that.id)
                && accountId.equals(that.accountId)
                && kind == that.kind
                && provider.equals(that.provider)
                && Arrays.equals(ciphertext, that.ciphertext)
                && Arrays.equals(nonce, that.nonce)
                && Objects.equals(expiresAt, that.expiresAt)
                && createdAt.equals(that.createdAt)
                && updatedAt.equals(that.updatedAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, accountId, kind, provider, Arrays.hashCode(ciphertext), Arrays.hashCode(nonce),
                keyVersion, expiresAt, createdAt, updatedAt);
    }

    @Override
    public String toString() {
        return "EncryptedCredential[id=" + id + ", accountId=" + accountId + ", kind=" + kind + ", provider="
                + provider + ", ciphertext=" + ciphertext.length + " bytes, nonce=" + nonce.length
                + " bytes, keyVersion=" + keyVersion + ", expiresAt=" + expiresAt + ", createdAt=" + createdAt
                + ", updatedAt=" + updatedAt + "]";
    }
}
