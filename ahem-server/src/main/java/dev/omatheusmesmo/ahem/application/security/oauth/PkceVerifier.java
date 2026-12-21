package dev.omatheusmesmo.ahem.application.security.oauth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/**
 * Validates PKCE challenges and verifiers strictly using S256 (RFC 7636).
 */
public final class PkceVerifier {

    public static final String METHOD_S256 = "S256";
    private static final int MIN_LENGTH = 43;
    private static final int MAX_LENGTH = 128;

    private PkceVerifier() {
    }

    public static boolean isValidMethod(String method) {
        return METHOD_S256.equals(method);
    }

    public static boolean isValidChallenge(String challenge) {
        return isUnreserved(challenge);
    }

    public static boolean isValidVerifier(String verifier) {
        return isUnreserved(verifier);
    }

    public static String computeChallenge(String verifier) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] digest = sha256.digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }

    public static boolean verifyS256(String verifier, String expectedChallenge) {
        if (!isValidVerifier(verifier) || !isValidChallenge(expectedChallenge)) {
            return false;
        }
        String computed = computeChallenge(verifier);
        return MessageDigest.isEqual(
                computed.getBytes(StandardCharsets.US_ASCII),
                expectedChallenge.getBytes(StandardCharsets.US_ASCII));
    }

    private static boolean isUnreserved(String value) {
        if (value == null || value.length() < MIN_LENGTH || value.length() > MAX_LENGTH) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean allowed = (c >= 'A' && c <= 'Z')
                    || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~';
            if (!allowed) {
                return false;
            }
        }
        return true;
    }
}
