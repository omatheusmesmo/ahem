package dev.omatheusmesmo.ahem.application.port;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

import javax.crypto.SecretKey;

/**
 * Cryptographic key provider for the token vault and TOTP secrets. Supports both key-releasing
 * providers (such as local configuration keys) and remote, non-key-releasing providers (such as
 * HashiCorp Vault or OpenBao Transit).
 */
public interface KeyProvider {

    /**
     * Stable identifier for this provider (for example {@code config} or {@code vault-transit}),
     * persisted on encrypted rows so cross-provider migration can decrypt each row with the
     * provider that sealed it.
     */
    String providerId();

    /**
     * Whether this provider has enough configuration to serve encrypt and decrypt calls.
     */
    default boolean isConfigured() {
        return true;
    }

    /**
     * Current key version used for new writes, or {@code 0} when a remote provider assigns versions
     * dynamically on each encryption call.
     */
    int activeVersion();

    /**
     * Returns the active raw key for key-releasing providers, or empty for remote providers that
     * never export key material.
     */
    default Optional<SecretKey> activeKey() {
        return Optional.empty();
    }

    /**
     * Returns the raw key for {@code version} for key-releasing providers, or empty for remote
     * providers that never export key material.
     */
    default Optional<SecretKey> key(int version) {
        return Optional.empty();
    }

    /**
     * Encrypts {@code plaintext} bound to {@code aad} under the provider's active key.
     */
    Sealed encrypt(byte[] plaintext, byte[] aad);

    /**
     * Decrypts a self-contained ciphertext (empty nonce) produced by a remote provider.
     */
    default byte[] decrypt(int keyVersion, byte[] ciphertext, byte[] aad) {
        return decrypt(keyVersion, ciphertext, new byte[0], aad);
    }

    /**
     * Decrypts {@code ciphertext} with {@code nonce} and {@code aad} under {@code keyVersion}.
     */
    byte[] decrypt(int keyVersion, byte[] ciphertext, byte[] nonce, byte[] aad);

    /**
     * Rotates the backing key when the provider manages key rotation itself, returning the new
     * active version. Providers whose versions come from static configuration return their current
     * {@link #activeVersion()}.
     */
    default int rotateKey() {
        return activeVersion();
    }

    /**
     * Reports whether this provider is currently ready to encrypt and decrypt secrets.
     */
    HealthStatus healthCheck();

    record Sealed(byte[] ciphertext, byte[] nonce, int keyVersion) {

        public Sealed {
            Objects.requireNonNull(ciphertext, "ciphertext");
            Objects.requireNonNull(nonce, "nonce");
            ciphertext = ciphertext.clone();
            nonce = nonce.clone();
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Sealed that
                    && keyVersion == that.keyVersion
                    && Arrays.equals(ciphertext, that.ciphertext)
                    && Arrays.equals(nonce, that.nonce);
        }

        @Override
        public int hashCode() {
            return Objects.hash(keyVersion, Arrays.hashCode(ciphertext), Arrays.hashCode(nonce));
        }

        @Override
        public String toString() {
            return "Sealed[ciphertext=" + ciphertext.length + " bytes, nonce=" + nonce.length + " bytes, keyVersion="
                    + keyVersion + "]";
        }
    }

    record HealthStatus(boolean up, String provider, Integer activeVersion, String reason) {

        public HealthStatus {
            Objects.requireNonNull(provider, "provider");
        }

        public static HealthStatus up(String provider, Integer activeVersion) {
            return new HealthStatus(true, provider, activeVersion, null);
        }

        public static HealthStatus down(String provider, String reason) {
            return new HealthStatus(false, provider, null, reason);
        }
    }
}
