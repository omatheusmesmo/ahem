package dev.omatheusmesmo.ahem.application.vault;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.CredentialRepository;
import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.domain.Credential;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Secret;

class EncryptedCredentialVaultTest {

    private static final String KEY_1 = base64Key(1);
    private static final String KEY_2 = base64Key(2);
    private static final Instant NOW = Instant.parse("2026-12-17T12:00:00Z");
    private static final Instant EXPIRY = Instant.parse("2027-02-15T12:00:00Z");
    private static final String TOKEN = "AQX-a-refresh-token-with-accents-çã-and-symbols/+=";

    private final InMemoryCredentials rows = new InMemoryCredentials();
    private final UUID account = UUID.randomUUID();

    @Test
    void storedCredentialIsReadBackWithItsExpiry() {
        EncryptedCredentialVault vault = vaultWith(Map.of("1", KEY_1), 1);

        vault.store(account, CredentialKind.REFRESH_TOKEN, Secret.of(TOKEN), EXPIRY);

        Credential read = vault.read(account, CredentialKind.REFRESH_TOKEN).orElseThrow();
        assertEquals(TOKEN, read.secret().reveal());
        assertEquals(EXPIRY, read.expiresAt());
        assertEquals(NOW, read.updatedAt());
        assertTrue(vault.read(account, CredentialKind.ACCESS_TOKEN).isEmpty());
        assertTrue(vault.read(UUID.randomUUID(), CredentialKind.REFRESH_TOKEN).isEmpty());
    }

    @Test
    void whatIsStoredIsNotThePlaintext() {
        vaultWith(Map.of("1", KEY_1), 1).store(account, CredentialKind.ACCESS_TOKEN, Secret.of(TOKEN), null);

        EncryptedCredential stored = rows.only();
        String asText = new String(stored.ciphertext(), StandardCharsets.ISO_8859_1);
        assertFalse(asText.contains("refresh-token"));
        assertEquals(AesGcmCipher.NONCE_BYTES, stored.nonce().length);
        assertEquals(TOKEN.getBytes(StandardCharsets.UTF_8).length + 16, stored.ciphertext().length);
    }

    @Test
    void storingAgainReplacesTheCredentialUnderAFreshNonce() {
        EncryptedCredentialVault vault = vaultWith(Map.of("1", KEY_1), 1);
        vault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of("first"), EXPIRY);
        EncryptedCredential first = rows.only();

        vault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of("first"), null);

        EncryptedCredential second = rows.only();
        assertEquals(first.id(), second.id());
        assertFalse(Arrays.equals(first.nonce(), second.nonce()));
        assertFalse(Arrays.equals(first.ciphertext(), second.ciphertext()));
        assertEquals(null, vault.read(account, CredentialKind.ACCESS_TOKEN).orElseThrow().expiresAt());
    }

    @Test
    void modifiedCiphertextFailsToDecrypt() {
        EncryptedCredentialVault vault = vaultWith(Map.of("1", KEY_1), 1);
        vault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of(TOKEN), null);
        EncryptedCredential stored = rows.only();
        byte[] flipped = stored.ciphertext().clone();
        flipped[3] ^= 0x01;
        rows.save(copyOf(stored, stored.accountId(), stored.kind(), flipped, stored.nonce()));

        CredentialDecryptionException failure = assertThrows(CredentialDecryptionException.class,
                () -> vault.read(account, CredentialKind.ACCESS_TOKEN));

        assertFalse(failure.getMessage().contains(TOKEN));
    }

    @Test
    void modifiedNonceFailsToDecrypt() {
        EncryptedCredentialVault vault = vaultWith(Map.of("1", KEY_1), 1);
        vault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of(TOKEN), null);
        EncryptedCredential stored = rows.only();
        byte[] flipped = stored.nonce().clone();
        flipped[0] ^= 0x01;
        rows.save(copyOf(stored, stored.accountId(), stored.kind(), stored.ciphertext(), flipped));

        assertThrows(CredentialDecryptionException.class, () -> vault.read(account, CredentialKind.ACCESS_TOKEN));
    }

    @Test
    void ciphertextCopiedToAnotherAccountFailsToDecrypt() {
        EncryptedCredentialVault vault = vaultWith(Map.of("1", KEY_1), 1);
        vault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of(TOKEN), null);
        EncryptedCredential stored = rows.only();
        UUID victim = UUID.randomUUID();
        rows.save(new EncryptedCredential(UUID.randomUUID(), victim, stored.kind(), stored.provider(),
                stored.ciphertext(), stored.nonce(), stored.keyVersion(), null, NOW, NOW, stored.ownerId(),
                stored.aadVersion()));

        assertThrows(CredentialDecryptionException.class, () -> vault.read(victim, CredentialKind.ACCESS_TOKEN));
        assertEquals(TOKEN, vault.read(account, CredentialKind.ACCESS_TOKEN).orElseThrow().secret().reveal());
    }

    @Test
    void aRowMovedToAnotherOwnerFailsToDecrypt() {
        EncryptedCredentialVault vault = vaultWith(Map.of("1", KEY_1), 1);
        vault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of(TOKEN), null);
        EncryptedCredential stored = rows.only();
        rows.save(new EncryptedCredential(stored.id(), account, stored.kind(), stored.provider(), stored.ciphertext(),
                stored.nonce(), stored.keyVersion(), null, NOW, NOW, UUID.randomUUID(), stored.aadVersion()));

        assertThrows(CredentialDecryptionException.class, () -> vault.read(account, CredentialKind.ACCESS_TOKEN));
    }

    @Test
    void aRowFromBeforeOwnersStaysReadableAndRotationBindsItToTheOwner() {
        ConfigKeyProvider keys = new ConfigKeyProvider(new VaultKeys(Map.of("1", KEY_1), 1));
        KeyProvider.Sealed sealed = keys.encrypt(TOKEN.getBytes(StandardCharsets.UTF_8),
                EncryptedCredentialVault.associatedData(account, CredentialKind.ACCESS_TOKEN));
        rows.save(new EncryptedCredential(UUID.randomUUID(), account, CredentialKind.ACCESS_TOKEN, sealed.ciphertext(),
                sealed.nonce(), sealed.keyVersion(), null, NOW, NOW));
        EncryptedCredentialVault vault = vaultWith(Map.of("1", KEY_1), 1);
        assertEquals(TOKEN, vault.read(account, CredentialKind.ACCESS_TOKEN).orElseThrow().secret().reveal());

        assertEquals(new VaultRotation(1, 1), vault.rotate());

        assertEquals(EncryptedCredentialVault.AAD_VERSION, rows.only().aadVersion());
        assertEquals(TOKEN, vault.read(account, CredentialKind.ACCESS_TOKEN).orElseThrow().secret().reveal());
    }

    @Test
    void ciphertextCopiedToAnotherKindFailsToDecrypt() {
        EncryptedCredentialVault vault = vaultWith(Map.of("1", KEY_1), 1);
        vault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of(TOKEN), null);
        EncryptedCredential stored = rows.only();
        rows.save(new EncryptedCredential(UUID.randomUUID(), account, CredentialKind.REFRESH_TOKEN, stored.provider(),
                stored.ciphertext(), stored.nonce(), stored.keyVersion(), null, NOW, NOW, stored.ownerId(),
                stored.aadVersion()));

        assertThrows(CredentialDecryptionException.class, () -> vault.read(account, CredentialKind.REFRESH_TOKEN));
    }

    @Test
    void credentialIsNotReadableWithAnotherKeyUnderTheSameVersion() {
        vaultWith(Map.of("1", KEY_1), 1).store(account, CredentialKind.ACCESS_TOKEN, Secret.of(TOKEN), null);

        EncryptedCredentialVault withTheWrongKey = vaultWith(Map.of("1", KEY_2), 1);

        assertThrows(CredentialDecryptionException.class,
                () -> withTheWrongKey.read(account, CredentialKind.ACCESS_TOKEN));
    }

    @Test
    void rowsWrittenWithTheOldKeyAreReadableAfterANewKeyBecomesActive() {
        vaultWith(Map.of("1", KEY_1), 1).store(account, CredentialKind.REFRESH_TOKEN, Secret.of(TOKEN), EXPIRY);

        EncryptedCredentialVault afterActivation = vaultWith(Map.of("1", KEY_1, "2", KEY_2), 2);

        assertEquals(TOKEN, afterActivation.read(account, CredentialKind.REFRESH_TOKEN).orElseThrow().secret().reveal());
        assertEquals(1, rows.only().keyVersion());
    }

    @Test
    void newWritesUseTheActiveKey() {
        EncryptedCredentialVault vault = vaultWith(Map.of("1", KEY_1, "2", KEY_2), 2);

        vault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of(TOKEN), null);

        assertEquals(2, rows.only().keyVersion());
    }

    @Test
    void rotationMovesEveryRowToTheActiveKeyAndTheOldKeyCanThenBeRemoved() {
        EncryptedCredentialVault before = vaultWith(Map.of("1", KEY_1), 1);
        UUID other = UUID.randomUUID();
        before.store(account, CredentialKind.ACCESS_TOKEN, Secret.of("access"), EXPIRY);
        before.store(account, CredentialKind.REFRESH_TOKEN, Secret.of("refresh"), null);
        before.store(other, CredentialKind.ACCESS_TOKEN, Secret.of("other"), null);
        EncryptedCredentialVault rotating = vaultWith(Map.of("1", KEY_1, "2", KEY_2), 2);
        rotating.store(other, CredentialKind.REFRESH_TOKEN, Secret.of("already current"), null);

        VaultRotation rotation = rotating.rotate();

        assertEquals(new VaultRotation(2, 3), rotation);
        assertTrue(rows.all().stream().allMatch(row -> row.keyVersion() == 2));
        EncryptedCredentialVault withoutTheOldKey = vaultWith(Map.of("2", KEY_2), 2);
        assertEquals("access", withoutTheOldKey.read(account, CredentialKind.ACCESS_TOKEN).orElseThrow().secret().reveal());
        assertEquals(EXPIRY, withoutTheOldKey.read(account, CredentialKind.ACCESS_TOKEN).orElseThrow().expiresAt());
        assertEquals("refresh", withoutTheOldKey.read(account, CredentialKind.REFRESH_TOKEN).orElseThrow().secret().reveal());
        assertEquals("other", withoutTheOldKey.read(other, CredentialKind.ACCESS_TOKEN).orElseThrow().secret().reveal());
        assertEquals(new VaultRotation(2, 0), withoutTheOldKey.rotate());
    }

    @Test
    void rotationGoesThroughMoreRowsThanOneBatch() {
        EncryptedCredentialVault before = vaultWith(Map.of("1", KEY_1), 1);
        for (int i = 0; i < 130; i++) {
            before.store(UUID.randomUUID(), CredentialKind.ACCESS_TOKEN, Secret.of("token-" + i), null);
        }

        VaultRotation rotation = vaultWith(Map.of("1", KEY_1, "2", KEY_2), 2).rotate();

        assertEquals(130, rotation.reencrypted());
        assertTrue(rows.all().stream().allMatch(row -> row.keyVersion() == 2));
    }

    @Test
    void rotationRefusesToRunWhileAKeyStillInUseIsMissing() {
        vaultWith(Map.of("1", KEY_1), 1).store(account, CredentialKind.ACCESS_TOKEN, Secret.of(TOKEN), null);
        EncryptedCredential untouched = rows.only();

        UnknownVaultKeyException unknown = assertThrows(UnknownVaultKeyException.class,
                () -> vaultWith(Map.of("2", KEY_2), 2).rotate());

        assertEquals(1, unknown.keyVersion());
        assertArrayEquals(untouched.ciphertext(), rows.only().ciphertext());
    }

    @Test
    void deleteRemovesEveryCredentialOfTheAccountOnly() {
        EncryptedCredentialVault vault = vaultWith(Map.of("1", KEY_1), 1);
        UUID other = UUID.randomUUID();
        vault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of("access"), null);
        vault.store(account, CredentialKind.REFRESH_TOKEN, Secret.of("refresh"), null);
        vault.store(other, CredentialKind.ACCESS_TOKEN, Secret.of("other"), null);

        vault.delete(account);

        assertTrue(vault.read(account, CredentialKind.ACCESS_TOKEN).isEmpty());
        assertTrue(vault.read(account, CredentialKind.REFRESH_TOKEN).isEmpty());
        assertEquals("other", vault.read(other, CredentialKind.ACCESS_TOKEN).orElseThrow().secret().reveal());
    }

    private EncryptedCredentialVault vaultWith(Map<String, String> keys, int activeVersion) {
        return new EncryptedCredentialVault(rows, new ConfigKeyProvider(new VaultKeys(keys, activeVersion)),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static EncryptedCredential copyOf(EncryptedCredential stored, UUID accountId, CredentialKind kind,
            byte[] ciphertext, byte[] nonce) {
        return new EncryptedCredential(stored.id(), accountId, kind, stored.provider(), ciphertext, nonce,
                stored.keyVersion(), stored.expiresAt(), stored.createdAt(), stored.updatedAt(), stored.ownerId(),
                stored.aadVersion());
    }

    private static String base64Key(int seed) {
        byte[] material = new byte[32];
        for (int i = 0; i < material.length; i++) {
            material[i] = (byte) (seed * 31 + i * 5);
        }
        return Base64.getEncoder().encodeToString(material);
    }

    private static final class InMemoryCredentials implements CredentialRepository {

        private final Map<UUID, EncryptedCredential> rows = new LinkedHashMap<>();

        @Override
        public Optional<UUID> ownerOfAccount(UUID accountId) {
            return Optional.of(accountId);
        }

        @Override
        public void save(EncryptedCredential credential) {
            rows.put(credential.id(), credential);
        }

        @Override
        public Optional<EncryptedCredential> find(UUID accountId, CredentialKind kind) {
            return rows.values().stream().filter(row -> row.accountId().equals(accountId) && row.kind() == kind)
                    .findFirst();
        }

        @Override
        public void deleteByAccount(UUID accountId) {
            rows.values().removeIf(row -> row.accountId().equals(accountId));
        }

        @Override
        public List<EncryptedCredential> findNotEncryptedWith(int keyVersion, int limit) {
            return rows.values().stream()
                    .filter(row -> row.keyVersion() != keyVersion || row.aadVersion() < EncryptedCredentialVault.AAD_VERSION)
                    .limit(limit).toList();
        }

        EncryptedCredential only() {
            assertEquals(1, rows.size());
            return rows.values().iterator().next();
        }

        List<EncryptedCredential> all() {
            return new ArrayList<>(rows.values());
        }
    }
}
