package dev.omatheusmesmo.ahem.application.vault;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * AES-256-GCM from the JDK, with a fresh random 96-bit nonce for every encryption and a 128-bit
 * authentication tag appended to the ciphertext.
 */
public final class AesGcmCipher {

    public static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private AesGcmCipher() {
    }

    /**
     * @param associatedData authenticated but not encrypted: decryption fails unless the same bytes
     *        are given again
     */
    public static Sealed encrypt(SecretKey key, byte[] plaintext, byte[] associatedData, SecureRandom random)
            throws GeneralSecurityException {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(associatedData);
        return new Sealed(cipher.doFinal(plaintext), nonce);
    }

    public static byte[] decrypt(SecretKey key, byte[] ciphertext, byte[] nonce, byte[] associatedData)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(associatedData);
        return cipher.doFinal(ciphertext);
    }

    public record Sealed(byte[] ciphertext, byte[] nonce) {

        @Override
        public boolean equals(Object other) {
            return other instanceof Sealed that
                    && Arrays.equals(ciphertext, that.ciphertext)
                    && Arrays.equals(nonce, that.nonce);
        }

        @Override
        public int hashCode() {
            return Objects.hash(Arrays.hashCode(ciphertext), Arrays.hashCode(nonce));
        }

        @Override
        public String toString() {
            return "Sealed[ciphertext=" + ciphertext.length + " bytes, nonce=" + nonce.length + " bytes]";
        }
    }
}
