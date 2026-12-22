package dev.omatheusmesmo.ahem.support;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Builds assertions shaped like the application tokens of Cloudflare Access, signed with keys made for the test.
 */
public final class ProxyTokens {

    public static final String ISSUER = "https://example.cloudflareaccess.com";
    public static final String AUDIENCE = "test-ui-audience";
    public static final String API_AUDIENCE = "test-api-audience";

    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private ProxyTokens() {
    }

    public static KeyPair newKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /**
     * Claims of a person signing in now. A {@code null} value removes a claim.
     */
    public static Map<String, Object> claims(String email) {
        long now = Instant.now().getEpochSecond();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("aud", new String[] { AUDIENCE });
        claims.put("email", email);
        claims.put("exp", now + 300);
        claims.put("iat", now);
        claims.put("nbf", now);
        claims.put("iss", ISSUER);
        claims.put("type", "app");
        claims.put("sub", "7335d417-61da-459d-899c-0a01c76a2f94");
        return claims;
    }

    /**
     * Claims of a service token: a common name, an empty subject, no e-mail address and no {@code nbf}.
     */
    public static Map<String, Object> serviceTokenClaims() {
        Map<String, Object> claims = claims(null);
        claims.remove("nbf");
        claims.put("aud", new String[] { API_AUDIENCE });
        claims.put("sub", "");
        claims.put("common_name", "0123456789abcdef.access");
        return claims;
    }

    public static String signed(KeyPair keys, String keyId, Map<String, Object> claims) {
        return signedWithHeader(keys, "{\"alg\":\"RS256\",\"kid\":\"" + keyId + "\",\"typ\":\"JWT\"}", claims);
    }

    /**
     * Signs with RSA and SHA-256 whatever the header says.
     */
    public static String signedWithHeader(KeyPair keys, String header, Map<String, Object> claims) {
        String content = content(header, claims);
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(keys.getPrivate());
            signature.update(content.getBytes(StandardCharsets.US_ASCII));
            return content + "." + ENCODER.encodeToString(signature.sign());
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static String unsigned(String keyId, Map<String, Object> claims) {
        return content("{\"alg\":\"none\",\"kid\":\"" + keyId + "\"}", claims) + ".";
    }

    /**
     * The algorithm confusion attack: an HMAC that uses the published public key as its secret.
     */
    public static String hmacWithPublicKey(KeyPair keys, String keyId, Map<String, Object> claims) {
        String content = content("{\"alg\":\"HS256\",\"kid\":\"" + keyId + "\"}", claims);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keys.getPublic().getEncoded(), "HmacSHA256"));
            return content + "." + ENCODER.encodeToString(mac.doFinal(content.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static String jwk(KeyPair keys, String keyId) {
        RSAPublicKey key = (RSAPublicKey) keys.getPublic();
        return "{\"kid\":\"" + keyId + "\",\"kty\":\"RSA\",\"alg\":\"RS256\",\"use\":\"sig\",\"n\":\""
                + number(key.getModulus()) + "\",\"e\":\"" + number(key.getPublicExponent()) + "\"}";
    }

    private static String number(BigInteger value) {
        byte[] bytes = value.toByteArray();
        return ENCODER.encodeToString(bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes);
    }

    private static String content(String header, Map<String, Object> claims) {
        String payload = claims.entrySet().stream()
                .filter(claim -> claim.getValue() != null)
                .map(claim -> "\"" + claim.getKey() + "\":" + json(claim.getValue()))
                .collect(Collectors.joining(",", "{", "}"));
        return ENCODER.encodeToString(header.getBytes(StandardCharsets.UTF_8)) + "."
                + ENCODER.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }

    private static String json(Object value) {
        if (value instanceof String[] values) {
            return Arrays.stream(values).map(ProxyTokens::json).collect(Collectors.joining(",", "[", "]"));
        }
        return value instanceof String text ? "\"" + text + "\"" : String.valueOf(value);
    }
}
