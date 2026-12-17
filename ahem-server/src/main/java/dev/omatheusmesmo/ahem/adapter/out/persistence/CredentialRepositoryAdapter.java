package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.CredentialRepository;
import dev.omatheusmesmo.ahem.application.vault.EncryptedCredential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class CredentialRepositoryAdapter implements CredentialRepository {

    private final PanacheCredentialRepository credentials;

    CredentialRepositoryAdapter(PanacheCredentialRepository credentials) {
        this.credentials = credentials;
    }

    @Override
    @Transactional
    public void save(EncryptedCredential credential) {
        CredentialEntity entity = credentials.findById(credential.id());
        if (entity == null) {
            entity = new CredentialEntity();
            entity.id = credential.id();
            entity.accountId = credential.accountId();
            entity.kind = credential.kind();
            entity.createdAt = credential.createdAt();
        }
        entity.ciphertext = credential.ciphertext();
        entity.nonce = credential.nonce();
        entity.keyVersion = credential.keyVersion();
        entity.expiresAt = credential.expiresAt();
        entity.updatedAt = credential.updatedAt();
        credentials.persist(entity);
    }

    @Override
    @Transactional
    public Optional<EncryptedCredential> find(UUID accountId, CredentialKind kind) {
        return credentials.find("accountId = ?1 and kind = ?2", accountId, kind).firstResultOptional()
                .map(CredentialRepositoryAdapter::toStored);
    }

    @Override
    @Transactional
    public void deleteByAccount(UUID accountId) {
        credentials.delete("accountId", accountId);
    }

    @Override
    @Transactional
    public List<EncryptedCredential> findNotEncryptedWith(int keyVersion, int limit) {
        return credentials.find("keyVersion <> ?1", Sort.ascending("id"), keyVersion).page(Page.ofSize(limit))
                .stream().map(CredentialRepositoryAdapter::toStored).toList();
    }

    private static EncryptedCredential toStored(CredentialEntity entity) {
        return new EncryptedCredential(entity.id, entity.accountId, entity.kind, entity.ciphertext, entity.nonce,
                entity.keyVersion, entity.expiresAt, entity.createdAt, entity.updatedAt);
    }
}
