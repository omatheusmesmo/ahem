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

    void deleteByAccount(UUID accountId);

    /**
     * At most {@code limit} credentials stored under a key other than {@code keyVersion}.
     */
    List<EncryptedCredential> findNotEncryptedWith(int keyVersion, int limit);
}
