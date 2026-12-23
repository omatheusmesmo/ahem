package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A human web UI user stored in PostgreSQL. The TOTP secret is kept encrypted with the vault key.
 * {@link #toString()} never prints the password hash or the encrypted TOTP secret.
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
        Instant updatedAt,
        UserAccount account) {

    /** A password hash that no password matches, for an administrator whose password was never configured. */
    public static final String NO_PASSWORD = "!";

    public AppUser {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(passwordHash, "passwordHash");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        Objects.requireNonNull(account, "account");
        totpSecretEnc = totpSecretEnc == null ? null : totpSecretEnc.clone();
        totpSecretNonce = totpSecretNonce == null ? null : totpSecretNonce.clone();
    }

    public boolean isBeingDeleted() {
        return account.status() == UserStatus.DELETING;
    }

    public boolean isActive() {
        return account.status() == UserStatus.ACTIVE;
    }

    public boolean isInstanceAdmin() {
        return account.instanceRole() == InstanceRole.INSTANCE_ADMIN;
    }

    public boolean hasUsablePassword() {
        return !NO_PASSWORD.equals(passwordHash);
    }

    /**
     * The content roles of a request made with a credential that carries {@code carried}: the intersection with
     * the ceiling of this user, computed from the current state, so that lowering the ceiling takes effect on
     * the next request.
     */
    public Set<Role> effectiveRoles(Set<Role> carried) {
        Set<Role> effective = EnumSet.noneOf(Role.class);
        effective.addAll(account.roleCeiling().implied());
        effective.retainAll(carried);
        return effective;
    }

    /**
     * Whether a credential that carries {@code carried} may administer the instance.
     */
    public boolean administersInstance(Set<Role> carried) {
        return isActive() && isInstanceAdmin() && carried.contains(Role.ADMIN);
    }

    public AppUser withAccount(UserAccount next, Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                totpEnabled, totpLastStep, sessionVersion, failedAttempts, lockedUntil, createdAt, now, next);
    }

    public AppUser disabled(Instant now) {
        return withIncrementedSessionVersion(now).withAccount(account.disabled(now), now);
    }

    public AppUser deleting(Instant now) {
        return withAccount(account.deleting(now), now);
    }

    public AppUser enabled(Instant now) {
        return withAccount(account.enabled(), now);
    }

    public AppUser withPassword(String name, String hash, Instant now) {
        return new AppUser(id, name, hash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion, totpEnabled,
                totpLastStep, sessionVersion + 1, 0, null, createdAt, now, account);
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    public AppUser withFailedAttempt(int nextAttempts, Instant nextLockedUntil, Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                totpEnabled, totpLastStep, sessionVersion, nextAttempts, nextLockedUntil, createdAt, now, account);
    }

    public AppUser withLoginSucceeded(Long nextTotpLastStep, Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                totpEnabled, nextTotpLastStep != null ? nextTotpLastStep : totpLastStep, sessionVersion, 0, null,
                createdAt, now, account);
    }

    public AppUser withConfirmedTotpSecret(String provider, byte[] ciphertext, byte[] nonce, int keyVersion,
            long acceptedStep, Instant now) {
        return new AppUser(id, username, passwordHash, provider, ciphertext, nonce, keyVersion, true, acceptedStep,
                sessionVersion + 1, 0, null, createdAt, now, account);
    }

    public AppUser withTotpEnabled(long acceptedStep, Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                true, acceptedStep, sessionVersion, 0, null, createdAt, now, account);
    }

    public AppUser withTotpLastStep(long acceptedStep, Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                totpEnabled, acceptedStep, sessionVersion, 0, null, createdAt, now, account);
    }

    public AppUser withTotpStepUsed(long acceptedStep, Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                totpEnabled, acceptedStep, sessionVersion, failedAttempts, lockedUntil, createdAt, now, account);
    }

    public AppUser withIncrementedSessionVersion(Instant now) {
        return new AppUser(id, username, passwordHash, totpProvider, totpSecretEnc, totpSecretNonce, totpKeyVersion,
                totpEnabled, totpLastStep, sessionVersion + 1, failedAttempts, lockedUntil, createdAt, now, account);
    }

    public AppUser withReencryptedTotpSecret(String provider, byte[] ciphertext, byte[] nonce, int keyVersion,
            Instant now) {
        return new AppUser(id, username, passwordHash, provider, ciphertext, nonce, keyVersion, totpEnabled, totpLastStep,
                sessionVersion, failedAttempts, lockedUntil, createdAt, now, account);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AppUser that
                && totpEnabled == that.totpEnabled
                && sessionVersion == that.sessionVersion
                && failedAttempts == that.failedAttempts
                && id.equals(that.id)
                && username.equals(that.username)
                && passwordHash.equals(that.passwordHash)
                && Objects.equals(totpProvider, that.totpProvider)
                && Arrays.equals(totpSecretEnc, that.totpSecretEnc)
                && Arrays.equals(totpSecretNonce, that.totpSecretNonce)
                && Objects.equals(totpKeyVersion, that.totpKeyVersion)
                && Objects.equals(totpLastStep, that.totpLastStep)
                && Objects.equals(lockedUntil, that.lockedUntil)
                && createdAt.equals(that.createdAt)
                && updatedAt.equals(that.updatedAt)
                && account.equals(that.account);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, username, passwordHash, totpProvider, Arrays.hashCode(totpSecretEnc),
                Arrays.hashCode(totpSecretNonce), totpKeyVersion, totpEnabled, totpLastStep, sessionVersion,
                failedAttempts, lockedUntil, createdAt, updatedAt, account);
    }

    @Override
    public String toString() {
        return "AppUser[id=" + id + ", username=" + username + ", passwordHash=***, totpProvider=" + totpProvider
                + ", totpSecret=***, totpKeyVersion=" + totpKeyVersion + ", totpEnabled=" + totpEnabled
                + ", totpLastStep=" + totpLastStep + ", sessionVersion=" + sessionVersion + ", failedAttempts="
                + failedAttempts + ", lockedUntil=" + lockedUntil + ", createdAt=" + createdAt + ", updatedAt="
                + updatedAt + ", instanceRole=" + account.instanceRole() + ", roleCeiling=" + account.roleCeiling()
                + ", status=" + account.status() + "]";
    }
}
