package dev.omatheusmesmo.ahem.application.vault;

/**
 * The configured vault key provider cannot currently be reached or cannot serve cryptographic
 * operations (for example a sealed Vault instance, expired credentials, or network failure).
 */
public class KeyProviderUnavailableException extends RuntimeException {

    private final String provider;

    public KeyProviderUnavailableException(String provider, String message) {
        super(message);
        this.provider = provider;
    }

    public KeyProviderUnavailableException(String provider, String message, Throwable cause) {
        super(message, cause);
        this.provider = provider;
    }

    public String provider() {
        return provider;
    }
}
