package dev.omatheusmesmo.ahem.adapter.out.vault.transit;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;

import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.AppRoleLoginRequest;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.AppRoleLoginResponse;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.DecryptRequest;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.DecryptResponse;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.DerivedDecryptRequest;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.DerivedEncryptRequest;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.EncryptRequest;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.EncryptResponse;
import dev.omatheusmesmo.ahem.adapter.out.vault.transit.VaultTransitApiClient.KeyInfoResponse;
import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.application.port.RegisteredKeyProvider;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderCryptoException;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderUnavailableException;
import io.quarkus.arc.properties.IfBuildProperty;

/**
 * Remote {@link KeyProvider} backed by the HashiCorp Vault / OpenBao Transit secrets engine HTTP
 * API. Key material never leaves Vault. Compiled out unless {@code ahem.vault.transit.enabled=true} is set at
 * build time.
 */
@IfBuildProperty(name = "ahem.vault.transit.enabled", stringValue = "true")
@ApplicationScoped
@RegisteredKeyProvider
public class VaultTransitKeyProvider implements KeyProvider {

    public static final String PROVIDER_ID = "vault-transit";
    private static final byte[] EMPTY_NONCE = new byte[0];

    private final VaultTransitConfig config;
    private final VaultTransitApiClient client;
    private final Clock clock;
    private final ReentrantLock authLock = new ReentrantLock();
    private volatile String cachedAppRoleToken;
    private volatile Instant appRoleTokenExpiresAt;

    @Inject
    public VaultTransitKeyProvider(
            VaultTransitConfig config,
            @RestClient VaultTransitApiClient client,
            Clock clock) {
        this.config = config;
        this.client = client;
        this.clock = clock;
    }

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public boolean isConfigured() {
        return hasText(config.url().orElse(null)) && (usesAppRole() || hasText(config.token().orElse(null)));
    }

    @Override
    public int activeVersion() {
        requireConfigured();
        KeyInfoResponse response = withToken(
                token -> client.readKey(config.mount(), config.keyName(), token, namespace()), false);
        if (response == null || response.data() == null || response.data().latestVersion() == null
                || response.data().latestVersion() <= 0) {
            throw new KeyProviderUnavailableException(PROVIDER_ID,
                    "Vault Transit key metadata response did not include a valid latest_version");
        }
        return response.data().latestVersion();
    }

    @Override
    public Sealed encrypt(byte[] plaintext, byte[] aad) {
        requireConfigured();
        String encodedPlaintext = Base64.getEncoder().encodeToString(plaintext);
        String encodedAad = Base64.getEncoder().encodeToString(aad);
        EncryptResponse response = withToken(token -> config.derived()
                ? client.encryptDerived(config.mount(), config.keyName(), token, namespace(),
                        new DerivedEncryptRequest(encodedPlaintext, encodedAad, encodedAad))
                : client.encrypt(config.mount(), config.keyName(), token, namespace(),
                        new EncryptRequest(encodedPlaintext, encodedAad)),
                false);
        if (response == null || response.data() == null || !hasText(response.data().ciphertext())) {
            throw new KeyProviderUnavailableException(PROVIDER_ID,
                    "Vault Transit encrypt response did not contain a ciphertext");
        }
        String ciphertext = response.data().ciphertext();
        int keyVersion = response.data().keyVersion() != null
                ? response.data().keyVersion()
                : parseVersionFromCiphertext(ciphertext);
        return new Sealed(ciphertext.getBytes(StandardCharsets.UTF_8), EMPTY_NONCE, keyVersion);
    }

    @Override
    public byte[] decrypt(int keyVersion, byte[] ciphertext, byte[] nonce, byte[] aad) {
        requireConfigured();
        String encodedCiphertext = new String(ciphertext, StandardCharsets.UTF_8);
        String encodedAad = Base64.getEncoder().encodeToString(aad);
        DecryptResponse response = withToken(token -> config.derived()
                ? client.decryptDerived(config.mount(), config.keyName(), token, namespace(),
                        new DerivedDecryptRequest(encodedCiphertext, encodedAad, encodedAad))
                : client.decrypt(config.mount(), config.keyName(), token, namespace(),
                        new DecryptRequest(encodedCiphertext, encodedAad)),
                true);
        if (response == null || response.data() == null || response.data().plaintext() == null) {
            throw new KeyProviderUnavailableException(PROVIDER_ID,
                    "Vault Transit decrypt response did not contain plaintext");
        }
        try {
            return Base64.getDecoder().decode(response.data().plaintext());
        } catch (IllegalArgumentException invalidBase64) {
            throw new KeyProviderCryptoException("Vault Transit returned invalid base64 plaintext", invalidBase64);
        }
    }

    @Override
    public int rotateKey() {
        requireConfigured();
        withToken(token -> {
            client.rotateKey(config.mount(), config.keyName(), token, namespace());
            return null;
        }, false);
        return activeVersion();
    }

    @Override
    public HealthStatus healthCheck() {
        if (!isConfigured()) {
            return HealthStatus.down(PROVIDER_ID,
                    "Vault Transit is not configured (set ahem.vault.transit.url and token or AppRole credentials)");
        }
        try {
            RestResponse<String> health = client.sysHealth();
            int status = health.getStatus();
            if (status != 200 && status != 429) {
                return HealthStatus.down(PROVIDER_ID, describeHealthStatus(status));
            }
        } catch (WebApplicationException failure) {
            int status = failure.getResponse() != null ? failure.getResponse().getStatus() : 0;
            if (status != 429) {
                return HealthStatus.down(PROVIDER_ID, describeHealthStatus(status));
            }
        } catch (ProcessingException failure) {
            return HealthStatus.down(PROVIDER_ID, "Vault Transit server is unreachable");
        } catch (RuntimeException failure) {
            return HealthStatus.down(PROVIDER_ID, "Vault Transit health check failed");
        }

        try {
            int version = activeVersion();
            return HealthStatus.up(PROVIDER_ID, version);
        } catch (KeyProviderUnavailableException unavailable) {
            return HealthStatus.down(PROVIDER_ID, unavailable.getMessage());
        }
    }

    private <T> T withToken(Function<String, T> call, boolean mapBadRequestToCrypto) {
        String token = resolveToken(false);
        try {
            return call.apply(token);
        } catch (WebApplicationException failure) {
            int status = failure.getResponse() != null ? failure.getResponse().getStatus() : 0;
            if ((status == 401 || status == 403) && usesAppRole()) {
                String refreshed = resolveToken(true);
                try {
                    return call.apply(refreshed);
                } catch (WebApplicationException retryFailure) {
                    throw translateHttpError(retryFailure, mapBadRequestToCrypto);
                } catch (ProcessingException retryIo) {
                    throw new KeyProviderUnavailableException(PROVIDER_ID, "Vault Transit server is unreachable",
                            retryIo);
                }
            }
            throw translateHttpError(failure, mapBadRequestToCrypto);
        } catch (ProcessingException ioFailure) {
            throw new KeyProviderUnavailableException(PROVIDER_ID, "Vault Transit server is unreachable", ioFailure);
        }
    }

    private RuntimeException translateHttpError(WebApplicationException failure, boolean mapBadRequestToCrypto) {
        int status = failure.getResponse() != null ? failure.getResponse().getStatus() : 0;
        if (mapBadRequestToCrypto && status == 400) {
            return new KeyProviderCryptoException("Vault Transit rejected ciphertext decryption", failure);
        }
        if (status == 401 || status == 403) {
            return new KeyProviderUnavailableException(PROVIDER_ID,
                    "Vault Transit authentication or authorization failed (HTTP " + status + ")", failure);
        }
        if (status == 404) {
            return new KeyProviderUnavailableException(PROVIDER_ID,
                    "Vault Transit mount or key was not found (HTTP 404)", failure);
        }
        if (status == 503) {
            return new KeyProviderUnavailableException(PROVIDER_ID, "Vault Transit server is sealed or unavailable",
                    failure);
        }
        return new KeyProviderUnavailableException(PROVIDER_ID,
                "Vault Transit request failed (HTTP " + status + ")", failure);
    }

    private String resolveToken(boolean forceRefresh) {
        if (!usesAppRole()) {
            return config.token().map(String::strip)
                    .filter(VaultTransitKeyProvider::hasText)
                    .orElseThrow(() -> new KeyProviderUnavailableException(PROVIDER_ID,
                            "Vault Transit token is not configured"));
        }
        Instant now = clock.instant();
        String existing = cachedAppRoleToken;
        Instant expiresAt = appRoleTokenExpiresAt;
        if (!forceRefresh && existing != null && expiresAt != null && now.isBefore(expiresAt)) {
            return existing;
        }
        authLock.lock();
        try {
            now = clock.instant();
            if (!forceRefresh && cachedAppRoleToken != null && appRoleTokenExpiresAt != null
                    && now.isBefore(appRoleTokenExpiresAt)) {
                return cachedAppRoleToken;
            }
            AppRoleLoginResponse login;
            try {
                login = client.loginAppRole(config.authMount(), namespace(),
                        new AppRoleLoginRequest(config.roleId().orElseThrow().strip(),
                                config.secretId().orElseThrow().strip()));
            } catch (WebApplicationException failure) {
                int status = failure.getResponse() != null ? failure.getResponse().getStatus() : 0;
                throw new KeyProviderUnavailableException(PROVIDER_ID,
                        "Vault AppRole login failed (HTTP " + status + ")", failure);
            } catch (ProcessingException ioFailure) {
                throw new KeyProviderUnavailableException(PROVIDER_ID, "Vault server unreachable during AppRole login",
                        ioFailure);
            }
            if (login == null || login.auth() == null || !hasText(login.auth().clientToken())) {
                throw new KeyProviderUnavailableException(PROVIDER_ID,
                        "Vault AppRole login response did not contain a client token");
            }
            long leaseSeconds = login.auth().leaseDuration() != null && login.auth().leaseDuration() > 0
                    ? login.auth().leaseDuration()
                    : 300L;
            long refreshAfterSeconds = Math.max(1L, (leaseSeconds * 4L) / 5L);
            cachedAppRoleToken = login.auth().clientToken();
            appRoleTokenExpiresAt = now.plusSeconds(refreshAfterSeconds);
            return cachedAppRoleToken;
        } finally {
            authLock.unlock();
        }
    }

    private void requireConfigured() {
        if (!isConfigured()) {
            throw new KeyProviderUnavailableException(PROVIDER_ID,
                    "Vault Transit is not configured (set ahem.vault.transit.url and token or AppRole credentials)");
        }
    }

    private boolean usesAppRole() {
        return hasText(config.roleId().orElse(null)) && hasText(config.secretId().orElse(null));
    }

    private String namespace() {
        return config.namespace().map(String::strip).filter(VaultTransitKeyProvider::hasText).orElse(null);
    }

    private static String describeHealthStatus(int status) {
        return switch (status) {
            case 501 -> "Vault is not initialized";
            case 503 -> "Vault is sealed";
            default -> "Vault health check returned HTTP " + status;
        };
    }

    static int parseVersionFromCiphertext(String ciphertext) {
        if (ciphertext != null && ciphertext.startsWith("vault:v")) {
            int secondColon = ciphertext.indexOf(':', 7);
            if (secondColon > 7) {
                try {
                    int parsed = Integer.parseInt(ciphertext.substring(7, secondColon));
                    if (parsed > 0) {
                        return parsed;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return 1;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
