package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.vault.EncryptedCredential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;

/**
 * Stores credentials in their encrypted form. Only the vault uses it.
 */
public interface CredentialRepository {

    void save(EncryptedCredential credential);

    Optional<EncryptedCredential> find(UUID accountId, CredentialKind kind);

    /** The user who owns the social account, whose id goes into what a ciphertext is bound to. */
    Optional<UUID> ownerOfAccount(UUID accountId);

    void deleteByAccount(UUID accountId);

    /**
     * At most {@code limit} credentials stored under a key other than {@code keyVersion}.
     */
    List<EncryptedCredential> findNotEncryptedWith(int keyVersion, int limit);

    /**
     * At most {@code limit} credentials not stored under {@code provider} and {@code keyVersion}.
     */
    default List<EncryptedCredential> findNotEncryptedWith(String provider, int keyVersion, int limit) {
        return findNotEncryptedWith(keyVersion, limit);
    }

    /**
     * At most {@code limit} credentials stored under {@code provider} (and optionally excluding
     * {@code excludeKeyVersion} when migrating within the same provider).
     */
    default List<EncryptedCredential> findByProvider(String provider, Integer excludeKeyVersion, int limit) {
        return findNotEncryptedWith(excludeKeyVersion != null ? excludeKeyVersion : -1, limit).stream()
                .filter(row -> provider.equals(row.provider()))
                .toList();
    }

    default long countNotEncryptedWith(String provider, int keyVersion) {
        return findNotEncryptedWith(provider, keyVersion, Integer.MAX_VALUE).size();
    }

    default long countByProvider(String provider, Integer excludeKeyVersion) {
        return findByProvider(provider, excludeKeyVersion, Integer.MAX_VALUE).size();
    }
}
