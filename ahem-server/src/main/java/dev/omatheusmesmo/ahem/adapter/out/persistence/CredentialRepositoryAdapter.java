package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.CredentialRepository;
import dev.omatheusmesmo.ahem.application.vault.EncryptedCredential;
import dev.omatheusmesmo.ahem.application.vault.EncryptedCredentialVault;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class CredentialRepositoryAdapter implements CredentialRepository {

    private final PanacheCredentialRepository credentials;

    private final PanacheSocialAccountRepository accounts;

    CredentialRepositoryAdapter(PanacheCredentialRepository credentials, PanacheSocialAccountRepository accounts) {
        this.credentials = credentials;
        this.accounts = accounts;
    }

    @Override
    @Transactional
    public Optional<UUID> ownerOfAccount(UUID accountId) {
        return accounts.findByIdOptional(accountId)
                .filter(account -> account.disconnectedAt == null)
                .map(account -> account.ownerUserId);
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
        entity.ownerUserId = credential.ownerId();
        entity.aadVersion = credential.aadVersion();
        entity.provider = credential.provider();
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
        return credentials.find("keyVersion <> ?1 or aadVersion < ?2", Sort.ascending("id"), keyVersion,
                EncryptedCredentialVault.AAD_VERSION).page(Page.ofSize(limit))
                .stream().map(CredentialRepositoryAdapter::toStored).toList();
    }

    @Override
    @Transactional
    public List<EncryptedCredential> findNotEncryptedWith(String provider, int keyVersion, int limit) {
        return credentials.find("provider <> ?1 or keyVersion <> ?2 or aadVersion < ?3", Sort.ascending("id"), provider,
                keyVersion, EncryptedCredentialVault.AAD_VERSION)
                .page(Page.ofSize(limit))
                .stream().map(CredentialRepositoryAdapter::toStored).toList();
    }

    @Override
    @Transactional
    public List<EncryptedCredential> findByProvider(String provider, Integer excludeKeyVersion, int limit) {
        if (excludeKeyVersion == null) {
            return credentials.find("provider = ?1", Sort.ascending("id"), provider)
                    .page(Page.ofSize(limit))
                    .stream().map(CredentialRepositoryAdapter::toStored).toList();
        }
        return credentials.find("provider = ?1 and (keyVersion <> ?2 or aadVersion < ?3)", Sort.ascending("id"),
                provider, excludeKeyVersion, EncryptedCredentialVault.AAD_VERSION)
                .page(Page.ofSize(limit))
                .stream().map(CredentialRepositoryAdapter::toStored).toList();
    }

    @Override
    @Transactional
    public long countNotEncryptedWith(String provider, int keyVersion) {
        return credentials.count("provider <> ?1 or keyVersion <> ?2 or aadVersion < ?3", provider, keyVersion,
                EncryptedCredentialVault.AAD_VERSION);
    }

    @Override
    @Transactional
    public long countByProvider(String provider, Integer excludeKeyVersion) {
        if (excludeKeyVersion == null) {
            return credentials.count("provider = ?1", provider);
        }
        return credentials.count("provider = ?1 and (keyVersion <> ?2 or aadVersion < ?3)", provider,
                excludeKeyVersion, EncryptedCredentialVault.AAD_VERSION);
    }

    private static EncryptedCredential toStored(CredentialEntity entity) {
        return new EncryptedCredential(entity.id, entity.accountId, entity.kind, entity.provider, entity.ciphertext,
                entity.nonce, entity.keyVersion, entity.expiresAt, entity.createdAt, entity.updatedAt,
                entity.ownerUserId, entity.aadVersion);
    }
}
