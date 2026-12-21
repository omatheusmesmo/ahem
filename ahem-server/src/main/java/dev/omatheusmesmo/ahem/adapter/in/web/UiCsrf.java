package dev.omatheusmesmo.ahem.adapter.in.web;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.ConfigProvider;

import io.vertx.core.http.Cookie;
import io.vertx.ext.web.RoutingContext;

@ApplicationScoped
public class UiCsrf {

    static final String SESSION_COOKIE = "ahem-session";
    static final String FORM_FIELD = "csrf-token";
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String KEY_PROPERTY = "quarkus.http.auth.session.encryption-key";
    private static final String DOMAIN_PREFIX = "ahem-ui-csrf:";

    private final byte[] signingKey;

    public UiCsrf() {
        this.signingKey = resolveKey();
    }

    public String token(RoutingContext context) {
        if (context == null || context.request() == null) {
            return "";
        }
        Cookie cookie = context.request().getCookie(SESSION_COOKIE);
        if (cookie == null || cookie.getValue() == null || cookie.getValue().isBlank()) {
            return "";
        }
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(hmacSha256(DOMAIN_PREFIX + cookie.getValue()));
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

    private byte[] hmacSha256(String value) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(signingKey, HMAC_ALGORITHM));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Failed to compute CSRF token", failure);
        }
    }

    private static byte[] resolveKey() {
        return ConfigProvider.getConfig()
                .getOptionalValue(KEY_PROPERTY, String.class)
                .map(String::strip)
                .filter(value -> !value.isEmpty())
                .map(value -> value.getBytes(StandardCharsets.UTF_8))
                .orElseGet(() -> {
                    byte[] fallback = new byte[32];
                    new SecureRandom().nextBytes(fallback);
                    return fallback;
                });
    }
}
