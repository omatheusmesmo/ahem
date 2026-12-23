package dev.omatheusmesmo.ahem.application.vault;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.port.CredentialRepository;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Secret;

/**
 * Encrypts each credential through the active {@link KeyProvider}. The owner, the account id and the kind are
 * authenticated with it as associated data, so a ciphertext copied to another row, or a row moved to another
 * user, does not decrypt.
 */
@ApplicationScoped
public class EncryptedCredentialVault implements CredentialVault {

    private static final Logger LOG = Logger.getLogger(EncryptedCredentialVault.class);

    /** Rows of a lower version are sealed again by rotation and by provider migration. */
    public static final int AAD_VERSION = 2;

    private static final int ROTATION_BATCH = 100;

    private final CredentialRepository credentials;
    private final KeyProvider keyProvider;
    private final KeyProviderLookup lookup;
    private final Clock clock;

    @Inject
    public EncryptedCredentialVault(
            CredentialRepository credentials,
            KeyProvider keyProvider,
            KeyProviderLookup lookup,
            Clock clock) {
        this.credentials = credentials;
        this.keyProvider = keyProvider;
        this.lookup = lookup;
        this.clock = clock;
    }

    public EncryptedCredentialVault(CredentialRepository credentials, KeyProvider keyProvider, Clock clock) {
        this(credentials, keyProvider, KeyProviderLookup.single(keyProvider), clock);
    }

    @Override
    @Transactional
    public void store(UUID accountId, CredentialKind kind, Secret secret, Instant expiresAt) {
        Instant now = clock.instant();
        Optional<EncryptedCredential> existing = credentials.find(accountId, kind);
        UUID id = existing.map(EncryptedCredential::id).orElseGet(UUID::randomUUID);
        Instant createdAt = existing.map(EncryptedCredential::createdAt).orElse(now);
        UUID ownerId = ownerOf(accountId);
        byte[] plaintext = secret.reveal().getBytes(StandardCharsets.UTF_8);
        try {
            credentials.save(seal(id, ownerId, accountId, kind, plaintext, expiresAt, createdAt, now));
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
        log("vault.stored", accountId, kind, Level.INFO, "credential stored");
    }

    @Override
    @Transactional
    public Optional<Credential> read(UUID accountId, CredentialKind kind) {
        return credentials.find(accountId, kind).map(stored -> {
            byte[] plaintext = open(stored);
            log("vault.read", accountId, kind, Level.DEBUG, "credential read");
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
        log("vault.deleted", accountId, null, Level.INFO, "credentials deleted");
    }

    @AcrossOwners
    @Override
    @Transactional
    public VaultRotation rotate() {
        int active = keyProvider.rotateKey();
        String activeProvider = keyProvider.providerId();
        Instant now = clock.instant();
        int reencrypted = 0;
        List<EncryptedCredential> stale = credentials.findNotEncryptedWith(activeProvider, active, ROTATION_BATCH);
        while (!stale.isEmpty()) {
            for (EncryptedCredential stored : stale) {
                byte[] plaintext = open(stored);
                try {
                    credentials.save(seal(stored.id(), ownerOf(stored.accountId()), stored.accountId(),
                            stored.kind(), plaintext, stored.expiresAt(), stored.createdAt(), now));
                } finally {
                    Arrays.fill(plaintext, (byte) 0);
                }
                reencrypted++;
            }
            stale = credentials.findNotEncryptedWith(activeProvider, active, ROTATION_BATCH);
        }
        LogFields.event("vault.rotated")
                .and(LogField.KEY_PROVIDER, activeProvider)
                .and(LogField.KEY_VERSION, active)
                .and(LogField.CREDENTIALS, reencrypted)
                .log(LOG, Level.INFO, "vault key rotated");
        return new VaultRotation(active, reencrypted);
    }

    @AcrossOwners
    @Transactional(TxType.REQUIRES_NEW)
    public void migrateOne(EncryptedCredential stored) {
        Instant now = clock.instant();
        byte[] plaintext = open(stored);
        try {
            credentials.save(seal(stored.id(), ownerOf(stored.accountId()), stored.accountId(), stored.kind(),
                    plaintext, stored.expiresAt(), stored.createdAt(), now));
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
    }

    private UUID ownerOf(UUID accountId) {
        return credentials.ownerOfAccount(accountId)
                .orElseThrow(() -> new IllegalStateException("There is no social account " + accountId));
    }

    private EncryptedCredential seal(UUID id, UUID ownerId, UUID accountId, CredentialKind kind, byte[] plaintext,
            Instant expiresAt, Instant createdAt, Instant now) {
        try {
            KeyProvider.Sealed sealed = keyProvider.encrypt(plaintext, associatedData(ownerId, accountId, kind));
            return new EncryptedCredential(id, accountId, kind, keyProvider.providerId(), sealed.ciphertext(),
                    sealed.nonce(), sealed.keyVersion(), expiresAt, createdAt, now, ownerId, AAD_VERSION);
        } catch (KeyProviderUnavailableException unavailable) {
            logUnavailable(keyProvider.providerId(), accountId, kind);
            throw unavailable;
        } catch (KeyProviderCryptoException failure) {
            throw new IllegalStateException("The vault could not encrypt a credential", failure);
        }
    }

    private byte[] open(EncryptedCredential stored) {
        KeyProvider provider = lookup.require(stored.provider());
        try {
            return provider.decrypt(stored.keyVersion(), stored.ciphertext(), stored.nonce(),
                    associatedData(stored));
        } catch (KeyProviderUnavailableException unavailable) {
            logUnavailable(stored.provider(), stored.accountId(), stored.kind());
            throw unavailable;
        } catch (KeyProviderCryptoException failure) {
            LogFields.event("vault.decrypt_failed")
                    .and(LogField.ACCOUNT_ID, stored.accountId())
                    .and(LogField.CREDENTIAL_KIND, stored.kind())
                    .and(LogField.KEY_PROVIDER, stored.provider())
                    .and(LogField.KEY_VERSION, stored.keyVersion())
                    .log(LOG, Level.ERROR, "credential cannot be decrypted");
            throw new CredentialDecryptionException(stored.accountId(), stored.kind(), stored.keyVersion(), failure);
        }
    }

    private static void log(String event, UUID accountId, CredentialKind kind, Level level, String message) {
        LogFields.event(event)
                .and(LogField.ACCOUNT_ID, accountId)
                .and(LogField.CREDENTIAL_KIND, kind)
                .log(LOG, level, message);
    }

    private static void logUnavailable(String provider, UUID accountId, CredentialKind kind) {
        LogFields.event("vault.unavailable")
                .and(LogField.KEY_PROVIDER, provider)
                .and(LogField.ACCOUNT_ID, accountId)
                .and(LogField.CREDENTIAL_KIND, kind)
                .log(LOG, Level.WARN, "vault key provider unavailable");
    }

    private static byte[] associatedData(EncryptedCredential stored) {
        return stored.aadVersion() < AAD_VERSION
                ? associatedData(stored.accountId(), stored.kind())
                : associatedData(stored.ownerId(), stored.accountId(), stored.kind());
    }

    /**
     * What a ciphertext is bound to. Public so that a test can produce a row the way the vault does.
     */
    public static byte[] associatedData(UUID ownerId, UUID accountId, CredentialKind kind) {
        return ("ahem:credential:v2:" + ownerId + ":" + accountId + ":" + kind.name())
                .getBytes(StandardCharsets.UTF_8);
    }

    /** What version 1 rows are bound to, from before accounts had owners. */
    public static byte[] associatedData(UUID accountId, CredentialKind kind) {
        return ("ahem:credential:" + accountId + ":" + kind.name()).getBytes(StandardCharsets.UTF_8);
    }
}
