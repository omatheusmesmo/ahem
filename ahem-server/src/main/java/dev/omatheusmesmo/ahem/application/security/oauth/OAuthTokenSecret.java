package dev.omatheusmesmo.ahem.application.security.oauth;

import java.security.SecureRandom;
import java.util.Base64;

import dev.omatheusmesmo.ahem.application.security.ApiKeySecret;

/**
 * Generates and validates opaque OAuth 2.1 tokens, authorization codes and public client ids. Only
 * SHA-256 hashes of tokens and codes are stored.
 */
public final class OAuthTokenSecret {

    public static final String ACCESS_MARKER = "aht_";
    public static final String REFRESH_MARKER = "ahr_";
    public static final String CODE_MARKER = "ahcode_";
    public static final String CLIENT_ID_MARKER = "ahc_";
    public static final String DEVICE_CODE_MARKER = "ahdc_";
    private static final int RANDOM_BYTES = 32;
    private static final int CLIENT_ID_BYTES = 18;
    private static final int MINIMUM_TOKEN_LENGTH = 36;

    private OAuthTokenSecret() {
    }

    public static String generateAccessToken(SecureRandom random) {
        return ACCESS_MARKER + randomBase64Url(random, RANDOM_BYTES);
    }

    public static String generateRefreshToken(SecureRandom random) {
        return REFRESH_MARKER + randomBase64Url(random, RANDOM_BYTES);
    }

    public static String generateCode(SecureRandom random) {
        return CODE_MARKER + randomBase64Url(random, RANDOM_BYTES);
    }

    public static String generateDeviceCode(SecureRandom random) {
        return DEVICE_CODE_MARKER + randomBase64Url(random, RANDOM_BYTES);
    }

    public static String generateClientId(SecureRandom random) {
        return CLIENT_ID_MARKER + randomBase64Url(random, CLIENT_ID_BYTES);
    }

    public static boolean isAccessTokenFormat(String token) {
        return hasMarkerAndEntropy(token, ACCESS_MARKER);
    }

    public static boolean isRefreshTokenFormat(String token) {
        return hasMarkerAndEntropy(token, REFRESH_MARKER);
    }

    public static boolean isCodeFormat(String code) {
        return hasMarkerAndEntropy(code, CODE_MARKER);
    }

    public static boolean isDeviceCodeFormat(String code) {
        return hasMarkerAndEntropy(code, DEVICE_CODE_MARKER);
    }

    public static String hash(String value) {
        return ApiKeySecret.hash(value);
    }

    private static boolean hasMarkerAndEntropy(String value, String marker) {
        return value != null && value.startsWith(marker) && value.length() >= MINIMUM_TOKEN_LENGTH
                && value.chars().allMatch(character -> character > ' ' && character < 127);
    }

    private static String randomBase64Url(SecureRandom random, int length) {
        byte[] bytes = new byte[length];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
