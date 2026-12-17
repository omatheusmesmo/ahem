package io.github.omatheusmesmo.ahem.application.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Format of an API key: {@code ahm_} followed by 256 random bits in base64url. A key has enough entropy
 * that a plain SHA-256 is a safe way to store it.
 */
public final class ApiKeySecret {

    public static final String MARKER = "ahm_";
    public static final int MINIMUM_LENGTH = 36;
    private static final int RANDOM_BYTES = 32;
    private static final int PREFIX_LENGTH = 12;

    private ApiKeySecret() {
    }

    public static String generate(SecureRandom random) {
        byte[] bytes = new byte[RANDOM_BYTES];
        random.nextBytes(bytes);
        return MARKER + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static boolean isWellFormed(String key) {
        return key != null && key.startsWith(MARKER) && key.length() >= MINIMUM_LENGTH
                && key.chars().allMatch(character -> character > ' ' && character < 127);
    }

    public static String hash(String key) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha256.digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }

    public static String prefix(String key) {
        return key.substring(0, Math.min(PREFIX_LENGTH, key.length()));
    }
}
