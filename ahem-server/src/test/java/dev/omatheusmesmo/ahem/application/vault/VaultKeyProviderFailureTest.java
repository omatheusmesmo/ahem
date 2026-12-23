package dev.omatheusmesmo.ahem.application.vault;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.eclipse.microprofile.health.HealthCheckResponse;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.adapter.in.health.VaultKeyHealthCheck;
import dev.omatheusmesmo.ahem.application.port.CredentialRepository;
import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Secret;
import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;

class VaultKeyProviderFailureTest {

    private static final Instant NOW = Instant.parse("2026-12-21T12:00:00Z");

    @Test
    void unavailableProviderNeverStoresUnencryptedFallback() {
        InMemoryCredentials rows = new InMemoryCredentials();
        KeyProvider unavailable = unavailableProvider("Vault is sealed");
        EncryptedCredentialVault vault = new EncryptedCredentialVault(rows, unavailable,
                Clock.fixed(NOW, ZoneOffset.UTC));

        assertThrows(KeyProviderUnavailableException.class,
                () -> vault.store(UUID.randomUUID(), CredentialKind.ACCESS_TOKEN, Secret.of("secret-token"), null));
        assertTrue(rows.rows.isEmpty());
    }

    @Test
    void unavailableProviderPropagatesOnRead() {
        InMemoryCredentials rows = new InMemoryCredentials();
        UUID account = UUID.randomUUID();
        rows.save(new EncryptedCredential(UUID.randomUUID(), account, CredentialKind.ACCESS_TOKEN, "vault-transit",
                "vault:v1:abc".getBytes(), new byte[0], 1, null, NOW, NOW));
        KeyProvider unavailable = unavailableProvider("Vault is sealed");
        EncryptedCredentialVault vault = new EncryptedCredentialVault(rows, unavailable,
                Clock.fixed(NOW, ZoneOffset.UTC));

        KeyProviderUnavailableException failure = assertThrows(KeyProviderUnavailableException.class,
                () -> vault.read(account, CredentialKind.ACCESS_TOKEN));

        assertEquals("vault-transit", failure.provider());
        assertTrue(failure.getMessage().contains("sealed"));
    }

    @Test
    void readinessReportsDownWithReasonWhenProviderIsUnavailable() {
        VaultKeyHealthCheck check = new VaultKeyHealthCheck(unavailableProvider("Vault is sealed"));

        HealthCheckResponse response = check.call();

        assertEquals(HealthCheckResponse.Status.DOWN, response.getStatus());
        assertEquals("vault-transit", response.getData().orElseThrow().get("provider"));
        assertEquals("Vault is sealed", response.getData().orElseThrow().get("reason"));
    }

    @Test
    void requestingUninstalledVaultTransitProviderFailsFastWithBuildHint() {
        ConfigKeyProvider configProvider = new ConfigKeyProvider(
                new VaultKeys(Map.of("1", Base64.getEncoder().encodeToString(new byte[32])), 1));

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> new KeyProviderRegistry(List.of(configProvider), "vault-transit"));

        assertTrue(failure.getMessage().contains("-Dahem.vault.transit.enabled=true"));
    }

    @Test
    void vaultKeysAllowsMissingConfigKeysWhenAnotherProviderIsActive() {
        VaultConfig config = new SmallRyeConfigBuilder()
                .withMapping(VaultConfig.class)
                .withSources(new EnvConfigSource(Map.of("AHEM_VAULT_PROVIDER", "vault-transit"), 300))
                .build()
                .getConfigMapping(VaultConfig.class);

        VaultKeys keys = new VaultKeys(config);

        assertFalse(keys.isConfigured());
        assertFalse(keys.hasActiveKey());
    }

    private static KeyProvider unavailableProvider(String reason) {
        return new KeyProvider() {
            @Override
            public String providerId() {
                return "vault-transit";
            }

            @Override
            public int activeVersion() {
                throw new KeyProviderUnavailableException("vault-transit", reason);
            }

            @Override
            public Sealed encrypt(byte[] plaintext, byte[] aad) {
                throw new KeyProviderUnavailableException("vault-transit", reason);
            }

            @Override
            public byte[] decrypt(int keyVersion, byte[] ciphertext, byte[] nonce, byte[] aad) {
                throw new KeyProviderUnavailableException("vault-transit", reason);
            }

            @Override
            public HealthStatus healthCheck() {
                return HealthStatus.down("vault-transit", reason);
            }
        };
    }

    private static final class InMemoryCredentials implements CredentialRepository {

        final Map<UUID, EncryptedCredential> rows = new LinkedHashMap<>();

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
    }
}
