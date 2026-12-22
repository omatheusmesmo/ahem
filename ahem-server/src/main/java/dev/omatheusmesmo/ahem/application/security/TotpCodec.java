package dev.omatheusmesmo.ahem.application.security;

import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.OptionalLong;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure JDK RFC 6238 TOTP (HMAC-SHA1, 30s period, 6 digits, +/-1 step skew) and RFC 4648 Base32.
 */
public final class TotpCodec {

    public static final int SECRET_BYTES = 20;
    public static final long PERIOD_SECONDS = 30L;
    public static final int DIGITS = 6;
    public static final int ALLOWED_SKEW_STEPS = 1;

    private static final String HMAC_SHA1 = "HmacSHA1";
    private static final char[] BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();
    private static final int[] BASE32_LOOKUP = buildLookup();

    private TotpCodec() {
    }

    public static byte[] generateSecret(SecureRandom random) {
        byte[] secret = new byte[SECRET_BYTES];
        random.nextBytes(secret);
        return secret;
    }

    public static long timeStep(Instant at) {
        return Math.floorDiv(at.getEpochSecond(), PERIOD_SECONDS);
    }

    public static String generateCode(byte[] secret, Instant at) {
        return generateCodeForStep(secret, timeStep(at), DIGITS);
    }

    public static String generateCodeForStep(byte[] secret, long step, int digits) {
        if (secret == null || secret.length == 0) {
            throw new IllegalArgumentException("TOTP secret must not be empty");
        }
        if (digits < 6 || digits > 8) {
            throw new IllegalArgumentException("Unsupported TOTP digit count: " + digits);
        }
        byte[] counter = ByteBuffer.allocate(8).putLong(step).array();
        byte[] hmac = hmacSha1(secret, counter);
        int offset = hmac[hmac.length - 1] & 0x0F;
        int binary = ((hmac[offset] & 0x7F) << 24)
                | ((hmac[offset + 1] & 0xFF) << 16)
                | ((hmac[offset + 2] & 0xFF) << 8)
                | (hmac[offset + 3] & 0xFF);
        int modulo = pow10(digits);
        int otp = binary % modulo;
        return String.format(Locale.ROOT, "%0" + digits + "d", otp);
    }

    /**
     * Verifies a 6-digit TOTP code allowing +/-1 time step skew and rejecting any step less than or
     * equal to {@code lastAcceptedStep} for replay protection.
     */
    public static OptionalLong verify(byte[] secret, String code, Instant at, Long lastAcceptedStep) {
        if (secret == null || secret.length == 0 || code == null) {
            return OptionalLong.empty();
        }
        String normalized = code.replace(" ", "").replace("-", "").strip();
        if (normalized.length() != DIGITS) {
            return OptionalLong.empty();
        }
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            if (ch < '0' || ch > '9') {
                return OptionalLong.empty();
            }
        }
        byte[] candidateBytes = normalized.getBytes(StandardCharsets.US_ASCII);
        long currentStep = timeStep(at);
        for (int offset = -ALLOWED_SKEW_STEPS; offset <= ALLOWED_SKEW_STEPS; offset++) {
            long step = currentStep + offset;
            if (step < 0) {
                continue;
            }
            if (lastAcceptedStep != null && step <= lastAcceptedStep) {
                continue;
            }
            String expected = generateCodeForStep(secret, step, DIGITS);
            if (MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII), candidateBytes)) {
                return OptionalLong.of(step);
            }
        }
        return OptionalLong.empty();
    }

    public static String encodeBase32(byte[] data) {
        if (data == null || data.length == 0) {
            return "";
        }
        StringBuilder out = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bitsLeft = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                bitsLeft -= 5;
                out.append(BASE32_ALPHABET[(buffer >> bitsLeft) & 0x1F]);
            }
        }
        if (bitsLeft > 0) {
            out.append(BASE32_ALPHABET[(buffer << (5 - bitsLeft)) & 0x1F]);
        }
        return out.toString();
    }

    public static byte[] decodeBase32(String encoded) {
        if (encoded == null) {
            throw new IllegalArgumentException("Base32 string must not be null");
        }
        String cleaned = encoded.toUpperCase(Locale.ROOT).replace(" ", "").replace("-", "").replace("=", "");
        byte[] out = new byte[(cleaned.length() * 5) / 8];
        int buffer = 0;
        int bitsLeft = 0;
        int index = 0;
        for (int i = 0; i < cleaned.length(); i++) {
            char ch = cleaned.charAt(i);
            int value = ch < 128 ? BASE32_LOOKUP[ch] : -1;
            if (value < 0) {
                throw new IllegalArgumentException("Invalid Base32 character");
            }
            buffer = (buffer << 5) | value;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                bitsLeft -= 8;
                out[index++] = (byte) ((buffer >> bitsLeft) & 0xFF);
            }
        }
        return index == out.length ? out : Arrays.copyOf(out, index);
    }

    public static String otpauthUri(String issuer, String username, String base32Secret) {
        String safeIssuer = issuer == null || issuer.isBlank() ? "Ahem" : issuer.strip();
        String safeUser = username == null || username.isBlank() ? "admin" : username.strip();
        String label = urlEncode(safeIssuer) + ":" + urlEncode(safeUser);
        return "otpauth://totp/" + label
                + "?secret=" + urlEncode(base32Secret)
                + "&issuer=" + urlEncode(safeIssuer)
                + "&algorithm=SHA1&digits=" + DIGITS
                + "&period=" + PERIOD_SECONDS;
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * HMAC-SHA1 is the algorithm of RFC 6238 that every authenticator app implements; several of them ignore the
     * {@code algorithm} parameter of the enrolment URI, so another hash would produce codes they cannot match.
     * The security of HMAC does not depend on the collision resistance that SHA-1 lost (RFC 6151, RFC 2104).
     */
    @SuppressWarnings("java:S4790")
    private static byte[] hmacSha1(byte[] secret, byte[] message) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA1);
            mac.init(new SecretKeySpec(secret, HMAC_SHA1));
            return mac.doFinal(message);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("HmacSHA1 is unavailable", failure);
        }
    }

    private static int pow10(int digits) {
        int result = 1;
        for (int i = 0; i < digits; i++) {
            result *= 10;
        }
        return result;
    }

    private static int[] buildLookup() {
        int[] lookup = new int[128];
        Arrays.fill(lookup, -1);
        for (int i = 0; i < BASE32_ALPHABET.length; i++) {
            lookup[BASE32_ALPHABET[i]] = i;
        }
        return lookup;
    }
}
