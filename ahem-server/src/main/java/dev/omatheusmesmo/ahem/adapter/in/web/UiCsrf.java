package dev.omatheusmesmo.ahem.adapter.in.web;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.ConfigProvider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec;
import io.vertx.core.http.Cookie;
import io.vertx.ext.web.RoutingContext;

/**
 * CSRF check of the web UI. {@code quarkus-rest-csrf} cannot leave out paths, so it would also reject the form posts of
 * the OAuth endpoints. Requested upstream in
 * <a href="https://github.com/quarkusio/quarkus/issues/44625">quarkusio/quarkus#44625</a>.
 */
@ApplicationScoped
public class UiCsrf {

    static final String SESSION_COOKIE = "ahem-session";
    static final String FORM_FIELD = "csrf-token";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String KEY_PROPERTY = "quarkus.http.auth.session.encryption-key";
    private static final String DOMAIN_PREFIX = "ahem-ui-csrf:";
    private static final String KEY_LABEL = "ahem-ui-csrf-hmac-key-v1";

    private final WebSessionCodec codec;
    private final byte[] signingKey;

    public UiCsrf(WebSessionCodec codec) {
        this.codec = codec;
        this.signingKey = deriveSigningKey(new SecureRandom());
    }

    public String token(RoutingContext context) {
        if (context == null || context.request() == null) {
            return "";
        }
        Cookie cookie = context.request().getCookie(SESSION_COOKIE);
        if (cookie == null || cookie.getValue() == null || cookie.getValue().isBlank()) {
            return "";
        }
        return codec.decodeSession(cookie.getValue())
                .map(session -> tokenFor(session.sessionId()))
                .orElse("");
    }

    public boolean valid(RoutingContext context, String submitted) {
        if (submitted == null || submitted.isBlank()) {
            return false;
        }
        String expected = token(context);
        if (expected.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                submitted.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Refuses the request when the submitted token is not the one of the session.
     */
    void require(RoutingContext context, String submitted) {
        if (!valid(context, submitted)) {
            throw ProblemType.CSRF_TOKEN_INVALID.problem()
                    .withDetail("The CSRF token is missing or does not match the session.")
                    .build();
        }
    }

    private String tokenFor(UUID sessionId) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(hmacSha256(signingKey, DOMAIN_PREFIX + sessionId));
    }

    private static byte[] hmacSha256(byte[] key, String value) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(key, HMAC_ALGORITHM));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Failed to compute CSRF token", failure);
        }
    }

    private static byte[] deriveSigningKey(SecureRandom random) {
        return hmacSha256(resolveKeyMaterial(random), KEY_LABEL);
    }

    private static byte[] resolveKeyMaterial(SecureRandom random) {
        return ConfigProvider.getConfig()
                .getOptionalValue(KEY_PROPERTY, String.class)
                .map(String::strip)
                .filter(value -> !value.isEmpty())
                .map(value -> value.getBytes(StandardCharsets.UTF_8))
                .orElseGet(() -> {
                    byte[] fallback = new byte[32];
                    random.nextBytes(fallback);
                    return fallback;
                });
    }
}
