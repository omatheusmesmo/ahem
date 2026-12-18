package dev.omatheusmesmo.ahem.application.vault;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.CredentialRepository;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Secret;

/**
 * Encrypts each credential with AES-256-GCM under the active key. The account id and the kind are
 * authenticated with it, so a ciphertext copied to another row does not decrypt there.
 */
@ApplicationScoped
public class EncryptedCredentialVault implements CredentialVault {

    private static final int ROTATION_BATCH = 100;

    private final CredentialRepository credentials;
    private final VaultKeys keys;
    private final Clock clock;
    private final SecureRandom random;

    public EncryptedCredentialVault(CredentialRepository credentials, VaultKeys keys, Clock clock) {
        this.credentials = credentials;
        this.keys = keys;
        this.clock = clock;
        this.random = new SecureRandom();
    }

    @Override
    @Transactional
    public void store(UUID accountId, CredentialKind kind, Secret secret, Instant expiresAt) {
        Instant now = clock.instant();
        Optional<EncryptedCredential> existing = credentials.find(accountId, kind);
        UUID id = existing.map(EncryptedCredential::id).orElseGet(UUID::randomUUID);
        Instant createdAt = existing.map(EncryptedCredential::createdAt).orElse(now);
        byte[] plaintext = secret.reveal().getBytes(StandardCharsets.UTF_8);
        try {
            credentials.save(seal(id, accountId, kind, plaintext, expiresAt, createdAt, now));
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    @Override
    @Transactional
    public Optional<Credential> read(UUID accountId, CredentialKind kind) {
        return credentials.find(accountId, kind).map(stored -> {
            byte[] plaintext = open(stored);
            try {
                return new Credential(Secret.of(new String(plaintext, StandardCharsets.UTF_8)), stored.expiresAt(),
                        stored.updatedAt());
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        });
    }

    @Override
    @Transactional
    public void delete(UUID accountId) {
        credentials.deleteByAccount(accountId);
    }

    @Override
    @Transactional
    public VaultRotation rotate() {
        int active = keys.activeVersion();
        Instant now = clock.instant();
        int reencrypted = 0;
        List<EncryptedCredential> stale = credentials.findNotEncryptedWith(active, ROTATION_BATCH);
        while (!stale.isEmpty()) {
            for (EncryptedCredential stored : stale) {
                byte[] plaintext = open(stored);
                try {
                    credentials.save(seal(stored.id(), stored.accountId(), stored.kind(), plaintext,
                            stored.expiresAt(), stored.createdAt(), now));
                } finally {
                    Arrays.fill(plaintext, (byte) 0);
                }
                reencrypted++;
            }
            stale = credentials.findNotEncryptedWith(active, ROTATION_BATCH);
        }
        return new VaultRotation(active, reencrypted);
    }

    private EncryptedCredential seal(UUID id, UUID accountId, CredentialKind kind, byte[] plaintext,
            Instant expiresAt, Instant createdAt, Instant now) {
        try {
            AesGcmCipher.Sealed sealed = AesGcmCipher.encrypt(keys.active(), plaintext,
                    associatedData(accountId, kind), random);
            return new EncryptedCredential(id, accountId, kind, sealed.ciphertext(), sealed.nonce(),
                    keys.activeVersion(), expiresAt, createdAt, now);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("The vault could not encrypt a credential", failure);
        }
    }

    private byte[] open(EncryptedCredential stored) {
        try {
            return AesGcmCipher.decrypt(keys.key(stored.keyVersion()), stored.ciphertext(), stored.nonce(),
                    associatedData(stored.accountId(), stored.kind()));
        } catch (GeneralSecurityException failure) {
            throw new CredentialDecryptionException(stored.accountId(), stored.kind(), stored.keyVersion(), failure);
        }
    }

    /**
     * What a ciphertext is bound to. Public so that a test can produce a row the way the vault does.
     */
    public static byte[] associatedData(UUID accountId, CredentialKind kind) {
        return ("ahem:credential:" + accountId + ":" + kind.name()).getBytes(StandardCharsets.UTF_8);
    }
}
