package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A human web UI user stored in PostgreSQL. The TOTP secret is kept encrypted with the vault key.
 */
public record AppUser(
        UUID id,
        String username,
        String passwordHash,
        String totpProvider,
        byte[] totpSecretEnc,
        byte[] totpSecretNonce,
        Integer totpKeyVersion,
        boolean totpEnabled,
        Long totpLastStep,
        int sessionVersion,
        int failedAttempts,
        Instant lockedUntil,
        Instant createdAt,
        Instant updatedAt) {

    public AppUser {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(passwordHash, "passwordHash");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        totpSecretEnc = totpSecretEnc == null ? null : totpSecretEnc.clone();
        totpSecretNonce = totpSecretNonce == null ? null : totpSecretNonce.clone();
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    public AppUser withFailedAttempt(int nextAttempts, Instant nextLockedUntil, Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                totpEnabled, totpLastStep, sessionVersion, nextAttempts, nextLockedUntil, createdAt, now);
    }

    public AppUser withLoginSucceeded(Long nextTotpLastStep, Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                totpEnabled, nextTotpLastStep != null ? nextTotpLastStep : totpLastStep, sessionVersion, 0, null,
                createdAt, now);
    }

    public AppUser withConfirmedTotpSecret(String provider, byte[] ciphertext, byte[] nonce, int keyVersion,
            long acceptedStep, Instant now) {
        return new AppUser(id, username, passwordHash, provider, ciphertext, nonce, keyVersion, true, acceptedStep,
                sessionVersion + 1, 0, null, createdAt, now);
    }

    public AppUser withTotpEnabled(long acceptedStep, Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                true, acceptedStep, sessionVersion, 0, null, createdAt, now);
    }

    public AppUser withTotpLastStep(long acceptedStep, Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                totpEnabled, acceptedStep, sessionVersion, 0, null, createdAt, now);
    }

    public AppUser withTotpStepUsed(long acceptedStep, Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                totpEnabled, acceptedStep, sessionVersion, failedAttempts, lockedUntil, createdAt, now);
    }

    public AppUser withIncrementedSessionVersion(Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                totpEnabled, totpLastStep, sessionVersion + 1, failedAttempts, lockedUntil, createdAt, now);
    }

    public AppUser withReencryptedTotpSecret(String provider, byte[] ciphertext, byte[] nonce, int keyVersion,
            Instant now) {
        return new AppUser(id, username, passwordHash, provider, ciphertext, nonce, keyVersion, totpEnabled, totpLastStep,
                sessionVersion, failedAttempts, lockedUntil, createdAt, now);
    }
}
