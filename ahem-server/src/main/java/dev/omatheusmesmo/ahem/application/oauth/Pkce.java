package dev.omatheusmesmo.ahem.application.oauth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;

/**
 * Generates random OAuth states and RFC 7636 S256 PKCE verifiers and challenges.
 */
public final class Pkce {

    private static final int TOKEN_BYTES = 32;

    private Pkce() {
    }

    public static String generateState(SecureRandom random) {
        return randomBase64Url(random);
    }

    public static String generateVerifier(SecureRandom random) {
        return randomBase64Url(random);
    }

    public static String codeChallenge(String verifier) {
        Objects.requireNonNull(verifier, "verifier");
        if (verifier.isBlank()) {
            throw new IllegalArgumentException("PKCE verifier cannot be blank");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hashed);
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }

    private static String randomBase64Url(SecureRandom random) {
        Objects.requireNonNull(random, "random");
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
