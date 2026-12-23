package dev.omatheusmesmo.ahem.application.vault;

/**
 * A cryptographic operation failed inside a {@code KeyProvider} (for example authentication tag
 * mismatch, wrong key, or tampered ciphertext).
 */
public class KeyProviderCryptoException extends RuntimeException {

    public KeyProviderCryptoException(String message, Throwable cause) {
        super(message, cause);
    }

    public KeyProviderCryptoException(String message) {
        super(message);
    }
}
