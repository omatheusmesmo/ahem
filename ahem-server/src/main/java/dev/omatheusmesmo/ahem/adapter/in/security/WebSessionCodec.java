package dev.omatheusmesmo.ahem.adapter.in.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.NewCookie;

import org.eclipse.microprofile.config.ConfigProvider;

import dev.omatheusmesmo.ahem.application.vault.AesGcmCipher;
import io.vertx.ext.web.RoutingContext;

/**
 * Encrypts and authenticates {@code ahem-session} and {@code ahem-totp-challenge} cookies using
 * AES-256-GCM keyed from {@code quarkus.http.auth.session.encryption-key}.
 */
@ApplicationScoped
public class WebSessionCodec {

    public static final String SESSION_COOKIE = "ahem-session";
    public static final String CHALLENGE_COOKIE = "ahem-totp-challenge";
    public static final String REDIRECT_COOKIE = "ahem-redirect";
    public static final String PENDING_ENROLMENT_COOKIE = "ahem-totp-enrolment";
    public static final String PENDING_ENROLMENT_PATH = "/ui/security";
    public static final String INVITATION_COOKIE = "ahem-invitation";
    public static final String INVITATION_PATH = "/ui/invitation";
    private static final String KEY_PROPERTY = "quarkus.http.auth.session.encryption-key";
    private static final byte[] SESSION_AAD = "ahem-web-session-v1".getBytes(StandardCharsets.UTF_8);
    private static final byte[] CHALLENGE_AAD = "ahem-totp-challenge-v1".getBytes(StandardCharsets.UTF_8);
    private static final byte[] ENROLMENT_AAD = "ahem-totp-enrolment-v1".getBytes(StandardCharsets.UTF_8);

    private static final byte[] INVITATION_AAD = "ahem-invitation-v1".getBytes(StandardCharsets.UTF_8);

    private final SecretKey key;
    private final SecureRandom random;

    public WebSessionCodec() {
        this.random = new SecureRandom();
        this.key = deriveKey(this.random);
    }

    public String encodeSession(WebSessionInfo info) {
        String payload = info.sessionId()
                + "|" + info.userId()
                + "|" + encodeField(info.username())
                + "|" + info.sessionVersion()
                + "|" + info.createdAt().toEpochMilli()
                + "|" + info.lastActiveAt().toEpochMilli()
                + "|" + (info.lastTotpVerifiedAt() == null ? "" : info.lastTotpVerifiedAt().toEpochMilli());
        return seal(payload, SESSION_AAD);
    }

    public Optional<WebSessionInfo> decodeSession(String cookieValue) {
        return unseal(cookieValue, SESSION_AAD).flatMap(payload -> {
            String[] parts = payload.split("\\|", -1);
            if (parts.length != 7) {
                return Optional.empty();
            }
            try {
                UUID sessionId = UUID.fromString(parts[0]);
                UUID userId = UUID.fromString(parts[1]);
                String username = decodeField(parts[2]);
                int sessionVersion = Integer.parseInt(parts[3]);
                Instant createdAt = Instant.ofEpochMilli(Long.parseLong(parts[4]));
                Instant lastActiveAt = Instant.ofEpochMilli(Long.parseLong(parts[5]));
                Instant lastTotp = parts[6].isEmpty() ? null : Instant.ofEpochMilli(Long.parseLong(parts[6]));
                return Optional.of(new WebSessionInfo(sessionId, userId, username, sessionVersion, createdAt,
                        lastActiveAt, lastTotp, false));
            } catch (RuntimeException invalid) {
                return Optional.empty();
            }
        });
    }

    public String encodeChallenge(PendingChallenge challenge) {
        String payload = challenge.challengeId()
                + "|" + challenge.userId()
                + "|" + challenge.expiresAt().toEpochMilli()
                + "|" + encodeField(challenge.redirectTo() == null ? "" : challenge.redirectTo());
        return seal(payload, CHALLENGE_AAD);
    }

    public Optional<PendingChallenge> decodeChallenge(String cookieValue) {
        return unseal(cookieValue, CHALLENGE_AAD).flatMap(payload -> {
            String[] parts = payload.split("\\|", -1);
            if (parts.length != 4) {
                return Optional.empty();
            }
            try {
                UUID challengeId = UUID.fromString(parts[0]);
                UUID userId = UUID.fromString(parts[1]);
                Instant expiresAt = Instant.ofEpochMilli(Long.parseLong(parts[2]));
                String redirectTo = decodeField(parts[3]);
                return Optional.of(new PendingChallenge(challengeId, userId, expiresAt,
                        redirectTo.isEmpty() ? null : redirectTo));
            } catch (RuntimeException invalid) {
                return Optional.empty();
            }
        });
    }

    public String encodePendingEnrolment(PendingEnrolment enrolment) {
        String payload = enrolment.userId()
                + "|" + enrolment.expiresAt().toEpochMilli()
                + "|" + Base64.getUrlEncoder().withoutPadding().encodeToString(enrolment.secret())
                + "|" + enrolment.sessionVersion();
        return seal(payload, ENROLMENT_AAD);
    }

    public Optional<PendingEnrolment> decodePendingEnrolment(String cookieValue) {
        return unseal(cookieValue, ENROLMENT_AAD).flatMap(payload -> {
            String[] parts = payload.split("\\|", -1);
            if (parts.length != 4) {
                return Optional.empty();
            }
            try {
                UUID userId = UUID.fromString(parts[0]);
                Instant expiresAt = Instant.ofEpochMilli(Long.parseLong(parts[1]));
                byte[] secret = Base64.getUrlDecoder().decode(parts[2]);
                int sessionVersion = Integer.parseInt(parts[3]);
                return Optional.of(new PendingEnrolment(userId, expiresAt, secret, sessionVersion));
            } catch (RuntimeException invalid) {
                return Optional.empty();
            }
        });
    }

    public String encodePendingAccount(PendingAccount pending) {
        String payload = encodeField(pending.tokenHash())
                + "|" + pending.expiresAt().toEpochMilli()
                + "|" + encodeField(pending.username())
                + "|" + encodeField(pending.displayName() == null ? "" : pending.displayName())
                + "|" + encodeField(pending.passwordHash())
                + "|" + Base64.getUrlEncoder().withoutPadding().encodeToString(pending.totpSecret());
        return seal(payload, INVITATION_AAD);
    }

    public Optional<PendingAccount> decodePendingAccount(String cookieValue) {
        return unseal(cookieValue, INVITATION_AAD).flatMap(payload -> {
            String[] parts = payload.split("\\|", -1);
            if (parts.length != 6) {
                return Optional.empty();
            }
            try {
                String displayName = decodeField(parts[3]);
                return Optional.of(new PendingAccount(decodeField(parts[0]),
                        Instant.ofEpochMilli(Long.parseLong(parts[1])), decodeField(parts[2]),
                        displayName.isEmpty() ? null : displayName, decodeField(parts[4]),
                        Base64.getUrlDecoder().decode(parts[5])));
            } catch (RuntimeException invalid) {
                return Optional.empty();
            }
        });
    }

    public NewCookie pendingAccountCookie(String value, boolean secure, int maxAgeSeconds) {
        return new NewCookie.Builder(INVITATION_COOKIE)
                .value(value)
                .path(INVITATION_PATH)
                .httpOnly(true)
                .secure(secure)
                .sameSite(NewCookie.SameSite.STRICT)
                .maxAge(maxAgeSeconds)
                .build();
    }

    public NewCookie pendingEnrolmentCookie(String value, boolean secure, int maxAgeSeconds) {
        return new NewCookie.Builder(PENDING_ENROLMENT_COOKIE)
                .value(value)
                .path(PENDING_ENROLMENT_PATH)
                .httpOnly(true)
                .secure(secure)
                .sameSite(NewCookie.SameSite.STRICT)
                .maxAge(maxAgeSeconds)
                .build();
    }

    public NewCookie clearPendingEnrolmentCookie(boolean secure) {
        return pendingEnrolmentCookie("", secure, 0);
    }

    public NewCookie sessionCookie(String value, boolean secure, int maxAgeSeconds) {
        return new NewCookie.Builder(SESSION_COOKIE)
                .value(value)
                .path("/")
                .httpOnly(true)
                .secure(secure)
                .sameSite(NewCookie.SameSite.STRICT)
                .maxAge(maxAgeSeconds)
                .build();
    }

    public NewCookie clearSessionCookie(boolean secure) {
        return sessionCookie("", secure, 0);
    }

    public NewCookie challengeCookie(String value, boolean secure, int maxAgeSeconds) {
        return new NewCookie.Builder(CHALLENGE_COOKIE)
                .value(value)
                .path("/")
                .httpOnly(true)
                .secure(secure)
                .sameSite(NewCookie.SameSite.STRICT)
                .maxAge(maxAgeSeconds)
                .build();
    }

    public NewCookie clearChallengeCookie(boolean secure) {
        return challengeCookie("", secure, 0);
    }

    public NewCookie clearRedirectCookie(boolean secure) {
        return new NewCookie.Builder(REDIRECT_COOKIE)
                .value("")
                .path("/")
                .httpOnly(true)
                .secure(secure)
                .sameSite(NewCookie.SameSite.STRICT)
                .maxAge(0)
                .build();
    }

    public static boolean isSecureRequest(RoutingContext context) {
        if (context == null || context.request() == null) {
            return false;
        }
        return context.request().isSSL() || "https".equalsIgnoreCase(context.request().scheme());
    }

    private String seal(String plaintext, byte[] aad) {
        try {
            AesGcmCipher.Sealed sealed = AesGcmCipher.encrypt(key, plaintext.getBytes(StandardCharsets.UTF_8), aad,
                    random);
            byte[] combined = new byte[sealed.nonce().length + sealed.ciphertext().length];
            System.arraycopy(sealed.nonce(), 0, combined, 0, sealed.nonce().length);
            System.arraycopy(sealed.ciphertext(), 0, combined, sealed.nonce().length, sealed.ciphertext().length);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(combined);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Failed to encrypt session cookie", failure);
        }
    }

    private Optional<String> unseal(String encoded, byte[] aad) {
        if (encoded == null || encoded.isBlank()) {
            return Optional.empty();
        }
        try {
            byte[] combined = Base64.getUrlDecoder().decode(encoded);
            if (combined.length <= AesGcmCipher.NONCE_BYTES + 16) {
                return Optional.empty();
            }
            byte[] nonce = new byte[AesGcmCipher.NONCE_BYTES];
            byte[] ciphertext = new byte[combined.length - AesGcmCipher.NONCE_BYTES];
            System.arraycopy(combined, 0, nonce, 0, nonce.length);
            System.arraycopy(combined, nonce.length, ciphertext, 0, ciphertext.length);
            byte[] plaintext = AesGcmCipher.decrypt(key, ciphertext, nonce, aad);
            return Optional.of(new String(plaintext, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException | GeneralSecurityException invalid) {
            return Optional.empty();
        }
    }

    private static String encodeField(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeField(String encoded) {
        return new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
    }

    private static SecretKey deriveKey(SecureRandom random) {
        byte[] material = ConfigProvider.getConfig()
                .getOptionalValue(KEY_PROPERTY, String.class)
                .map(String::strip)
                .filter(value -> !value.isEmpty())
                .map(value -> value.getBytes(StandardCharsets.UTF_8))
                .orElseGet(() -> {
                    byte[] fallback = new byte[32];
                    random.nextBytes(fallback);
                    return fallback;
                });
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(material);
            return new SecretKeySpec(hash, "AES");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    /**
     * What an invited person chose, waiting for the first code of the new authenticator. It is bound to the hash
     * of the invitation token, so it serves only that invitation.
     */
    public record PendingAccount(String tokenHash, Instant expiresAt, String username, String displayName,
            String passwordHash, byte[] totpSecret) {

        @Override
        public boolean equals(Object other) {
            return other instanceof PendingAccount that
                    && Objects.equals(tokenHash, that.tokenHash)
                    && Objects.equals(expiresAt, that.expiresAt)
                    && Objects.equals(username, that.username)
                    && Objects.equals(displayName, that.displayName)
                    && Objects.equals(passwordHash, that.passwordHash)
                    && MessageDigest.isEqual(totpSecret, that.totpSecret);
        }

        @Override
        public int hashCode() {
            return Objects.hash(tokenHash, expiresAt, username, displayName, passwordHash,
                    Arrays.hashCode(totpSecret));
        }

        @Override
        public String toString() {
            return "PendingAccount[username=" + username + ", expiresAt=" + expiresAt + ", secrets=***]";
        }
    }

    public record PendingChallenge(UUID challengeId, UUID userId, Instant expiresAt, String redirectTo) {
    }

    /**
     * A TOTP enrolment that still waits for its first code. The secret is compared without stopping at the first
     * different byte, and {@link #toString()} never prints it.
     */
    public record PendingEnrolment(UUID userId, Instant expiresAt, byte[] secret, int sessionVersion) {

        @Override
        public boolean equals(Object other) {
            return other instanceof PendingEnrolment that
                    && sessionVersion == that.sessionVersion
                    && Objects.equals(userId, that.userId)
                    && Objects.equals(expiresAt, that.expiresAt)
                    && MessageDigest.isEqual(secret, that.secret);
        }

        @Override
        public int hashCode() {
            return Objects.hash(userId, expiresAt, Arrays.hashCode(secret), sessionVersion);
        }

        @Override
        public String toString() {
            return "PendingEnrolment[userId=" + userId + ", expiresAt=" + expiresAt + ", secret=***, sessionVersion="
                    + sessionVersion + "]";
        }
    }
}
