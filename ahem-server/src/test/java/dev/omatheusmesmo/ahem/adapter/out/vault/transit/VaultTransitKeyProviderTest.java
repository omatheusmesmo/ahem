package dev.omatheusmesmo.ahem.adapter.out.vault.transit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.jboss.resteasy.reactive.RestResponse;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderCryptoException;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderUnavailableException;

class VaultTransitKeyProviderTest {

    private static final Instant START = Instant.parse("2026-12-21T12:00:00Z");

    @Test
    void encryptsAndDecryptsRoundTripWithAssociatedData() {
        FakeTransitClient client = new FakeTransitClient("static-token");
        VaultTransitKeyProvider provider = new VaultTransitKeyProvider(
                staticTokenConfig("static-token", false), client, Clock.fixed(START, ZoneOffset.UTC));

        byte[] plaintext = "oauth-refresh-token-secret".getBytes(StandardCharsets.UTF_8);
        byte[] aad = "ahem:credential:123:REFRESH_TOKEN".getBytes(StandardCharsets.UTF_8);

        KeyProvider.Sealed sealed = provider.encrypt(plaintext, aad);

        assertEquals(1, sealed.keyVersion());
        assertEquals(0, sealed.nonce().length);
        assertTrue(new String(sealed.ciphertext(), StandardCharsets.UTF_8).startsWith("vault:v1:"));
        assertTrue(provider.activeKey().isEmpty());
        assertTrue(provider.key(1).isEmpty());

        byte[] decrypted = provider.decrypt(sealed.keyVersion(), sealed.ciphertext(), aad);
        assertArrayEquals(plaintext, decrypted);
    }

    @Test
    void derivedModePassesContextAndRejectsMismatchedAad() {
        FakeTransitClient client = new FakeTransitClient("static-token");
        VaultTransitKeyProvider provider = new VaultTransitKeyProvider(
                staticTokenConfig("static-token", true), client, Clock.fixed(START, ZoneOffset.UTC));

        byte[] plaintext = "totp-secret-bytes".getBytes(StandardCharsets.UTF_8);
        byte[] aad = "app_user:456:totp_secret".getBytes(StandardCharsets.UTF_8);

        KeyProvider.Sealed sealed = provider.encrypt(plaintext, aad);
        assertTrue(client.lastUsedDerived);

        byte[] decrypted = provider.decrypt(sealed.keyVersion(), sealed.ciphertext(), aad);
        assertArrayEquals(plaintext, decrypted);

        byte[] wrongAad = "app_user:999:totp_secret".getBytes(StandardCharsets.UTF_8);
        assertThrows(KeyProviderCryptoException.class,
                () -> provider.decrypt(sealed.keyVersion(), sealed.ciphertext(), wrongAad));
    }

    @Test
    void rotateKeyIncrementsVaultVersion() {
        FakeTransitClient client = new FakeTransitClient("static-token");
        VaultTransitKeyProvider provider = new VaultTransitKeyProvider(
                staticTokenConfig("static-token", false), client, Clock.fixed(START, ZoneOffset.UTC));

        assertEquals(1, provider.activeVersion());
        int rotated = provider.rotateKey();
        assertEquals(2, rotated);
        assertEquals(2, provider.activeVersion());

        KeyProvider.Sealed sealed = provider.encrypt("next".getBytes(StandardCharsets.UTF_8),
                "aad".getBytes(StandardCharsets.UTF_8));
        assertEquals(2, sealed.keyVersion());
        assertTrue(new String(sealed.ciphertext(), StandardCharsets.UTF_8).startsWith("vault:v2:"));
    }

    @Test
    void appRoleLogsInCachesTokenAndRefreshesOnExpiryOrForbidden() {
        FakeTransitClient client = new FakeTransitClient("approle-token-1");
        MutableClock clock = new MutableClock(START);
        VaultTransitKeyProvider provider = new VaultTransitKeyProvider(
                appRoleConfig("role-1", "secret-1"), client, clock);

        provider.encrypt("one".getBytes(StandardCharsets.UTF_8), "aad".getBytes(StandardCharsets.UTF_8));
        provider.encrypt("two".getBytes(StandardCharsets.UTF_8), "aad".getBytes(StandardCharsets.UTF_8));
        assertEquals(1, client.appRoleLogins.get());

        clock.advanceSeconds(900);
        client.validToken = "approle-token-2";
        provider.encrypt("three".getBytes(StandardCharsets.UTF_8), "aad".getBytes(StandardCharsets.UTF_8));
        assertEquals(2, client.appRoleLogins.get());

        client.validToken = "approle-token-3";
        provider.encrypt("four".getBytes(StandardCharsets.UTF_8), "aad".getBytes(StandardCharsets.UTF_8));
        assertEquals(3, client.appRoleLogins.get());
    }

    @Test
    void sealedOrUnreachableVaultThrowsUnavailableAndReportsHealthDown() {
        FakeTransitClient client = new FakeTransitClient("static-token");
        VaultTransitKeyProvider provider = new VaultTransitKeyProvider(
                staticTokenConfig("static-token", false), client, Clock.fixed(START, ZoneOffset.UTC));

        KeyProvider.HealthStatus up = provider.healthCheck();
        assertTrue(up.up());
        assertEquals("vault-transit", up.provider());
        assertEquals(1, up.activeVersion());

        client.healthStatus = 503;
        client.failWithHttpStatus = 503;
        KeyProvider.HealthStatus sealed = provider.healthCheck();
        assertFalse(sealed.up());
        assertTrue(sealed.reason().contains("sealed"));
        assertThrows(KeyProviderUnavailableException.class,
                () -> provider.encrypt("secret".getBytes(StandardCharsets.UTF_8), "aad".getBytes(StandardCharsets.UTF_8)));

        client.unreachable = true;
        KeyProvider.HealthStatus unreachable = provider.healthCheck();
        assertFalse(unreachable.up());
        assertTrue(unreachable.reason().contains("unreachable"));
        assertThrows(KeyProviderUnavailableException.class,
                () -> provider.encrypt("secret".getBytes(StandardCharsets.UTF_8), "aad".getBytes(StandardCharsets.UTF_8)));
    }

    private static VaultTransitConfig staticTokenConfig(String token, boolean derived) {
        return new TestConfig(true, Optional.of("http://vault.test:8200"), "transit", "ahem", Optional.empty(),
                Optional.of(token), "approle", Optional.empty(), Optional.empty(), derived);
    }

    private static VaultTransitConfig appRoleConfig(String roleId, String secretId) {
        return new TestConfig(true, Optional.of("http://vault.test:8200"), "transit", "ahem", Optional.empty(),
                Optional.empty(), "approle", Optional.of(roleId), Optional.of(secretId), false);
    }

    private record TestConfig(
            boolean enabled,
            Optional<String> url,
            String mount,
            String keyName,
            Optional<String> namespace,
            Optional<String> token,
            String authMount,
            Optional<String> roleId,
            Optional<String> secretId,
            boolean derived) implements VaultTransitConfig {
    }

    private static final class MutableClock extends Clock {

        private Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
        }

        void advanceSeconds(long seconds) {
            current = current.plusSeconds(seconds);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }

    private static final class FakeTransitClient implements VaultTransitApiClient {

        private final Map<String, StoredCipher> store = new HashMap<>();
        private final AtomicInteger counter = new AtomicInteger();
        final AtomicInteger appRoleLogins = new AtomicInteger();
        int latestVersion = 1;
        String validToken;
        int healthStatus = 200;
        int failWithHttpStatus = 0;
        boolean unreachable = false;
        boolean lastUsedDerived = false;

        FakeTransitClient(String validToken) {
            this.validToken = validToken;
        }

        @Override
        public EncryptResponse encrypt(String mount, String keyName, String token, String namespace,
                EncryptRequest request) {
            lastUsedDerived = false;
            checkAvailable(token);
            return doEncrypt(request.plaintext(), request.associatedData());
        }

        @Override
        public EncryptResponse encryptDerived(String mount, String keyName, String token, String namespace,
                DerivedEncryptRequest request) {
            lastUsedDerived = true;
            checkAvailable(token);
            return doEncrypt(request.plaintext(), request.context() + ":" + request.associatedData());
        }

        @Override
        public DecryptResponse decrypt(String mount, String keyName, String token, String namespace,
                DecryptRequest request) {
            checkAvailable(token);
            return doDecrypt(request.ciphertext(), request.associatedData());
        }

        @Override
        public DecryptResponse decryptDerived(String mount, String keyName, String token, String namespace,
                DerivedDecryptRequest request) {
            checkAvailable(token);
            return doDecrypt(request.ciphertext(), request.context() + ":" + request.associatedData());
        }

        @Override
        public RestResponse<Void> rotateKey(String mount, String keyName, String token, String namespace) {
            checkAvailable(token);
            latestVersion++;
            return RestResponse.noContent();
        }

        @Override
        public KeyInfoResponse readKey(String mount, String keyName, String token, String namespace) {
            checkAvailable(token);
            return new KeyInfoResponse(new KeyInfoData(latestVersion));
        }

        @Override
        public AppRoleLoginResponse loginAppRole(String authMount, String namespace, AppRoleLoginRequest request) {
            if (unreachable) {
                throw new ProcessingException("Connection refused");
            }
            appRoleLogins.incrementAndGet();
            return new AppRoleLoginResponse(new AppRoleAuth(validToken, 1000L));
        }

        @Override
        public RestResponse<String> sysHealth() {
            if (unreachable) {
                throw new ProcessingException("Connection refused");
            }
            return RestResponse.status(Response.Status.fromStatusCode(healthStatus), "{}");
        }

        private EncryptResponse doEncrypt(String b64Plaintext, String aad) {
            String ciphertext = "vault:v" + latestVersion + ":"
                    + Base64.getEncoder()
                            .encodeToString(("cipher-" + counter.incrementAndGet()).getBytes(StandardCharsets.UTF_8));
            store.put(ciphertext, new StoredCipher(b64Plaintext, aad));
            return new EncryptResponse(new EncryptData(ciphertext, latestVersion));
        }

        private DecryptResponse doDecrypt(String ciphertext, String aad) {
            StoredCipher stored = store.get(ciphertext);
            if (stored == null || !stored.aad().equals(aad)) {
                throw new WebApplicationException(Response.status(400).build());
            }
            return new DecryptResponse(new DecryptData(stored.b64Plaintext()));
        }

        private void checkAvailable(String token) {
            if (unreachable) {
                throw new ProcessingException("Connection refused");
            }
            if (failWithHttpStatus != 0) {
                throw new WebApplicationException(Response.status(failWithHttpStatus).build());
            }
            if (!validToken.equals(token)) {
                throw new WebApplicationException(Response.status(403).build());
            }
        }

        private record StoredCipher(String b64Plaintext, String aad) {
        }
    }
}
