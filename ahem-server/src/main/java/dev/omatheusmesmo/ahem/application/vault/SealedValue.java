package dev.omatheusmesmo.ahem.application.vault;

import java.util.Objects;

/** A value as it is stored: the provider that sealed it, the ciphertext, the nonce and the key version. */
public final class SealedValue {

    private final String provider;
    private final byte[] ciphertext;
    private final byte[] nonce;
    private final int keyVersion;

    public SealedValue(String provider, byte[] ciphertext, byte[] nonce, int keyVersion) {
        this.provider = Objects.requireNonNull(provider, "provider");
        this.ciphertext = ciphertext.clone();
        this.nonce = nonce.clone();
        this.keyVersion = keyVersion;
    }

    public String provider() {
        return provider;
    }

    public byte[] ciphertext() {
        return ciphertext.clone();
    }

    public byte[] nonce() {
        return nonce.clone();
    }

    public int keyVersion() {
        return keyVersion;
    }
}
