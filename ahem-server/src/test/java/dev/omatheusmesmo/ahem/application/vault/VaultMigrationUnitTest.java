package dev.omatheusmesmo.ahem.application.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import dev.omatheusmesmo.ahem.application.oauth.NetworkAppService;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.CredentialRepository;
import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.application.port.NetworkAppRepository;
import dev.omatheusmesmo.ahem.application.port.UserSettingsRepository;
import dev.omatheusmesmo.ahem.application.port.UserSettingsRepository.Stored;
import dev.omatheusmesmo.ahem.application.settings.UserSettingsService;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.NetworkApp;
import dev.omatheusmesmo.ahem.domain.Secret;

class VaultMigrationUnitTest {

    private static UserSettingsService noUserSettings(KeyProviderRegistry registry) {
        return new UserSettingsService(new NoUserSettings(), null, registry.active(), registry,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void theWebhookOfAUserMovesToTheNewProviderAndStillOpens() {
        NoUserSettings rows = new NoUserSettings();
        ConfigKeyProvider configProvider = new ConfigKeyProvider(new VaultKeys(Map.of("1", KEY_1), 1));
        AppUserRepository users = Mockito.mock(AppUserRepository.class);
        UUID owner = UUID.randomUUID();
        UserSettingsService before = new UserSettingsService(rows, users, configProvider,
                new KeyProviderRegistry(List.of(configProvider), ConfigKeyProvider.PROVIDER_ID),
                Clock.fixed(NOW, ZoneOffset.UTC));
        before.save(owner, null, "https://93.184.216.34/hook", "made-up-webhook-secret");

        FlakyRemoteProvider remote = new FlakyRemoteProvider(Integer.MAX_VALUE);
        KeyProviderRegistry registry = new KeyProviderRegistry(List.of(configProvider, remote), "vault-transit");
        UserSettingsService after = new UserSettingsService(rows, users, registry.active(), registry,
                Clock.fixed(NOW, ZoneOffset.UTC));
        assertEquals(1, after.reencrypt("config"));
        assertEquals(0, after.countNeedingReencryption(null));
        assertEquals("made-up-webhook-secret", after.webhook(owner).orElseThrow().secret().reveal());
    }

    private static final class NoUserSettings implements UserSettingsRepository {

        private final Map<UUID, Stored> rows = new HashMap<>();

        @Override
        public Optional<Stored> find(UUID ownerId) {
            return Optional.ofNullable(rows.get(ownerId));
        }

        @Override
        public void save(UUID ownerId, Stored settings, Instant now) {
            rows.put(ownerId, settings);
        }

        @Override
        public boolean resealWebhook(UUID ownerId, SealedValue expected, SealedValue sealed) {
            rows.put(ownerId, new Stored(rows.get(ownerId).xMonthlyBudgetUsd(), sealed));
            return true;
        }

        @Override
        public List<UUID> ownersWithWebhookAcrossOwners() {
            return List.copyOf(rows.keySet());
        }
    }

    private static NetworkAppService noNetworkApps(KeyProviderRegistry registry) {
        return networkApps(new MemoryNetworkApps(), registry);
    }

    private static NetworkAppService networkApps(MemoryNetworkApps rows, KeyProviderRegistry registry) {
        return new NetworkAppService(rows, null, null, registry.active(), registry,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void theSecretOfADeveloperAppMovesToTheNewProviderAndStillOpens() {
        MemoryNetworkApps rows = new MemoryNetworkApps();
        ConfigKeyProvider configProvider = new ConfigKeyProvider(new VaultKeys(Map.of("1", KEY_1), 1));
        UUID owner = UUID.randomUUID();
        NetworkAppService before = networkApps(rows,
                new KeyProviderRegistry(List.of(configProvider), ConfigKeyProvider.PROVIDER_ID));
        NetworkApp app = before.save(owner, Network.X, "client", Secret.of("made-up-secret"));

        FlakyRemoteProvider remote = new FlakyRemoteProvider(Integer.MAX_VALUE);
        NetworkAppService after = networkApps(rows,
                new KeyProviderRegistry(List.of(configProvider, remote), "vault-transit"));
        assertEquals(1, after.countNeedingReencryption("config"));
        assertEquals(1, after.reencrypt("config"));
        assertEquals(0, after.countNeedingReencryption(null));
        assertEquals(0, after.reencrypt(null));
        assertEquals("vault-transit", rows.findSecret(owner, app.id()).orElseThrow().provider());
        assertEquals("made-up-secret",
                after.credentials(owner, Network.X, app.id()).orElseThrow().clientSecret().reveal());
    }

    private static final class MemoryNetworkApps implements NetworkAppRepository {

        private final Map<UUID, NetworkApp> apps = new HashMap<>();
        private final Map<UUID, SealedValue> secrets = new HashMap<>();

        @Override
        public void save(NetworkApp app, SealedValue secret) {
            apps.put(app.id(), app);
            secrets.put(app.id(), secret);
        }

        @Override
        public Optional<NetworkApp> findByNetwork(UUID ownerId, Network network) {
            return apps.values().stream().filter(app -> app.ownerId().equals(ownerId) && app.network() == network)
                    .findFirst();
        }

        @Override
        public Optional<NetworkApp> findById(UUID ownerId, UUID id) {
            return Optional.ofNullable(apps.get(id));
        }

        @Override
        public List<NetworkApp> list(UUID ownerId) {
            return List.of();
        }

        @Override
        public Optional<SealedValue> findSecret(UUID ownerId, UUID id) {
            return Optional.ofNullable(secrets.get(id));
        }

        @Override
        public boolean reseal(UUID ownerId, UUID id, SealedValue expected, SealedValue sealed) {
            secrets.put(id, sealed);
            return true;
        }

        @Override
        public boolean isUsedByAnAccount(UUID ownerId, UUID id) {
            return false;
        }

        @Override
        public void delete(UUID ownerId, UUID id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<NetworkApp> listAcrossOwners() {
            return List.copyOf(apps.values());
        }
    }

    private static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");
    private static final String KEY_1 = base64Key(1);

    @Test
    void crossProviderMigrationCanBeInterruptedAndResumedIdempotently() {
        InMemoryCredentials rows = new InMemoryCredentials();
        ConfigKeyProvider configProvider = new ConfigKeyProvider(new VaultKeys(Map.of("1", KEY_1), 1));
        EncryptedCredentialVault beforeVault = new EncryptedCredentialVault(rows, configProvider,
                Clock.fixed(NOW, ZoneOffset.UTC));

        List<UUID> accounts = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            UUID account = UUID.randomUUID();
            accounts.add(account);
            beforeVault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of("token-" + i), null);
        }
        assertTrue(rows.all().stream().allMatch(row -> "config".equals(row.provider())));

        FlakyRemoteProvider remote = new FlakyRemoteProvider(2);
        KeyProviderRegistry registry = new KeyProviderRegistry(List.of(configProvider, remote), "vault-transit");
        EncryptedCredentialVault afterVault = new EncryptedCredentialVault(rows, registry.active(), registry,
                Clock.fixed(NOW, ZoneOffset.UTC));
        VaultMigrationService migrationService = new VaultMigrationService(rows, afterVault, null, noNetworkApps(registry),
                noUserSettings(registry),
                registry.active());

        assertThrows(KeyProviderUnavailableException.class, () -> migrationService.migrate("config"));

        long migratedSoFar = rows.all().stream().filter(row -> "vault-transit".equals(row.provider())).count();
        long remainingSoFar = rows.all().stream().filter(row -> "config".equals(row.provider())).count();
        assertEquals(2, migratedSoFar);
        assertEquals(3, remainingSoFar);

        remote.failAfterEncrypts = Integer.MAX_VALUE;
        VaultMigration resumed = migrationService.migrate("config");
        assertEquals("vault-transit", resumed.targetProvider());
        assertEquals(1, resumed.targetKeyVersion());
        assertEquals(3, resumed.credentialsMigrated());
        assertEquals(0, resumed.remaining());
        assertTrue(rows.all().stream().allMatch(row -> "vault-transit".equals(row.provider())));

        VaultMigration idempotent = migrationService.migrate("config");
        assertEquals(0, idempotent.credentialsMigrated());
        assertEquals(0, idempotent.remaining());

        EncryptedCredentialVault remoteOnlyVault = new EncryptedCredentialVault(rows, remote,
                Clock.fixed(NOW, ZoneOffset.UTC));
        for (int i = 0; i < accounts.size(); i++) {
            assertEquals("token-" + i,
                    remoteOnlyVault.read(accounts.get(i), CredentialKind.ACCESS_TOKEN).orElseThrow().secret().reveal());
        }
    }

    private static String base64Key(int seed) {
        byte[] material = new byte[32];
        for (int i = 0; i < material.length; i++) {
            material[i] = (byte) (seed * 29 + i * 7);
        }
        return Base64.getEncoder().encodeToString(material);
    }

    private static final class FlakyRemoteProvider implements KeyProvider {

        private final Map<String, Stored> store = new LinkedHashMap<>();
        int failAfterEncrypts;
        private int encryptCount;

        FlakyRemoteProvider(int failAfterEncrypts) {
            this.failAfterEncrypts = failAfterEncrypts;
        }

        @Override
        public String providerId() {
            return "vault-transit";
        }

        @Override
        public int activeVersion() {
            return 1;
        }

        @Override
        public Sealed encrypt(byte[] plaintext, byte[] aad) {
            if (encryptCount >= failAfterEncrypts) {
                throw new KeyProviderUnavailableException("vault-transit", "Simulated mid-migration Vault outage");
            }
            encryptCount++;
            String token = "vault:v1:enc-" + encryptCount;
            store.put(token, new Stored(plaintext.clone(), aad.clone()));
            return new Sealed(token.getBytes(StandardCharsets.UTF_8), new byte[0], 1);
        }

        @Override
        public byte[] decrypt(int keyVersion, byte[] ciphertext, byte[] nonce, byte[] aad) {
            String token = new String(ciphertext, StandardCharsets.UTF_8);
            Stored entry = store.get(token);
            if (entry == null || !java.util.Arrays.equals(entry.aad(), aad)) {
                throw new KeyProviderCryptoException("AAD or ciphertext mismatch");
            }
            return entry.plaintext().clone();
        }

        @Override
        public HealthStatus healthCheck() {
            return HealthStatus.up("vault-transit", 1);
        }

        private record Stored(byte[] plaintext, byte[] aad) {
        }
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
            return rows.values().stream()
                    .filter(row -> row.accountId().equals(accountId) && row.kind() == kind)
                    .findFirst();
        }

        @Override
        public void deleteByAccount(UUID accountId) {
            rows.values().removeIf(row -> row.accountId().equals(accountId));
        }

        @Override
        public List<EncryptedCredential> findNotEncryptedWith(int keyVersion, int limit) {
            return rows.values().stream().filter(row -> row.keyVersion() != keyVersion).limit(limit).toList();
        }

        @Override
        public List<EncryptedCredential> findNotEncryptedWith(String provider, int keyVersion, int limit) {
            return rows.values().stream()
                    .filter(row -> !provider.equals(row.provider()) || row.keyVersion() != keyVersion)
                    .limit(limit)
                    .toList();
        }

        @Override
        public List<EncryptedCredential> findByProvider(String provider, Integer excludeKeyVersion, int limit) {
            return rows.values().stream()
                    .filter(row -> provider.equals(row.provider())
                            && (excludeKeyVersion == null || row.keyVersion() != excludeKeyVersion))
                    .limit(limit)
                    .toList();
        }

        List<EncryptedCredential> all() {
            return new ArrayList<>(rows.values());
        }
    }
}
