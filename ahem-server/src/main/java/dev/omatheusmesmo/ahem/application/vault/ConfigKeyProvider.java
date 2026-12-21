package dev.omatheusmesmo.ahem.application.vault;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Optional;

import javax.crypto.SecretKey;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.application.port.RegisteredKeyProvider;

/**
 * Default key-releasing {@link KeyProvider} backed by AES-256-GCM keys from configuration (or
 * {@code AHEM_VAULT_KEYS_*_FILE} Docker secrets).
 */
@ApplicationScoped
@RegisteredKeyProvider
public class ConfigKeyProvider implements KeyProvider {

    public static final String PROVIDER_ID = "config";

    private final VaultKeys keys;
    private final SecureRandom random;

    @Inject
    public ConfigKeyProvider(VaultKeys keys) {
        this.keys = keys;
        this.random = new SecureRandom();
    }

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public boolean isConfigured() {
        return keys.isConfigured();
    }

    @Override
    public int activeVersion() {
        return keys.activeVersion();
    }

    @Override
    public Optional<SecretKey> activeKey() {
        return Optional.ofNullable(keys.active());
    }

    @Override
    public Optional<SecretKey> key(int version) {
        return Optional.of(keys.key(version));
    }

    @Override
    public Sealed encrypt(byte[] plaintext, byte[] aad) {
        SecretKey active = keys.active();
        if (active == null) {
            throw new KeyProviderUnavailableException(PROVIDER_ID,
                    "Active config vault key version " + keys.activeVersion() + " is not configured");
        }
        try {
            AesGcmCipher.Sealed sealed = AesGcmCipher.encrypt(active, plaintext, aad, random);
            return new Sealed(sealed.ciphertext(), sealed.nonce(), keys.activeVersion());
        } catch (GeneralSecurityException failure) {
            throw new KeyProviderCryptoException("The vault could not encrypt with the config key provider", failure);
        }
    }

    @Override
    public byte[] decrypt(int keyVersion, byte[] ciphertext, byte[] nonce, byte[] aad) {
        SecretKey secretKey = keys.key(keyVersion);
        try {
            return AesGcmCipher.decrypt(secretKey, ciphertext, nonce, aad);
        } catch (GeneralSecurityException failure) {
            throw new KeyProviderCryptoException("Failed to decrypt ciphertext with config key version " + keyVersion,
                    failure);
        }
    }

    @Override
    public HealthStatus healthCheck() {
        if (!keys.hasActiveKey()) {
            return HealthStatus.down(PROVIDER_ID,
                    "Active config vault key version " + keys.activeVersion() + " is not loaded");
        }
        return HealthStatus.up(PROVIDER_ID, keys.activeVersion());
    }
}
