package dev.omatheusmesmo.ahem.application.security;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.application.port.PasswordHasher;
import dev.omatheusmesmo.ahem.application.port.ProxyIdentityBinding;
import dev.omatheusmesmo.ahem.application.port.RecoveryCodeRepository;
import dev.omatheusmesmo.ahem.application.security.proxy.ProxyIdentity;
import dev.omatheusmesmo.ahem.application.vault.ConfigKeyProvider;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderCryptoException;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderLookup;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.AuditEvent;
import dev.omatheusmesmo.ahem.domain.RecoveryCode;

@ApplicationScoped
public class AppUserService {

    public static final int RECOVERY_CODE_COUNT = 10;
    static final String PASSWORD_SCOPE = "password";
    static final String STEP_UP_SCOPE = "rest-step-up";
    private static final char[] RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final Duration MAX_LOCKOUT_DELAY = Duration.ofSeconds(5);

    private final AppUserRepository users;
    private final RecoveryCodeRepository recoveryCodes;
    private final PasswordHasher hasher;
    private final KeyProvider keyProvider;
    private final KeyProviderLookup keyProviderLookup;
    private final WebSecurityConfig config;
    private final AuditService audit;
    private final FailureWindowLimiter throttle;
    private final ProxyIdentityBinding proxyBinding;
    private final Clock clock;
    private final SecureRandom random;
    private volatile String dummyPasswordHash;

    public AppUserService(
            AppUserRepository users,
            RecoveryCodeRepository recoveryCodes,
            PasswordHasher hasher,
            KeyProvider keyProvider,
            KeyProviderLookup keyProviderLookup,
            WebSecurityConfig config,
            AuditService audit,
            FailureWindowLimiter throttle,
            ProxyIdentityBinding proxyBinding,
            Clock clock) {
        this.users = users;
        this.recoveryCodes = recoveryCodes;
        this.hasher = hasher;
        this.keyProvider = keyProvider;
        this.keyProviderLookup = keyProviderLookup;
        this.config = config;
        this.audit = audit;
        this.throttle = throttle;
        this.proxyBinding = proxyBinding;
        this.clock = clock;
        this.random = new SecureRandom();
    }

    /**
     * Seeds the initial admin user from configuration only when {@code app_user} is empty.
     */
    @Transactional
    public boolean seedIfEmpty(String username, String passwordHash) {
        if (passwordHash == null || passwordHash.isBlank()) {
            return false;
        }
        String trimmedHash = passwordHash.strip();
        if (!hasher.isValidPhcHash(trimmedHash)) {
            throw new IllegalStateException("ahem.admin.password-hash is not a valid Argon2id PHC hash"
                    + " ($argon2id$v=19$m=...,t=...,p=...$<salt>$<hash>) with at least a 16-byte salt and"
                    + " 32-byte hash. In a Compose .env file the value needs single quotes.");
        }
        if (!users.isEmpty()) {
            return false;
        }
        Instant now = clock.instant();
        String effectiveUser = username == null || username.isBlank() ? "admin" : username.strip();
        users.save(new AppUser(UUID.randomUUID(), effectiveUser, trimmedHash, null, null, null, null, false, null, 1,
                0, null, now, now));
        return true;
    }

    @Transactional
    public Optional<AppUser> findById(UUID id) {
        return users.findById(id);
    }

    @Transactional
    public Optional<AppUser> findPrimaryUser() {
        List<AppUser> all = users.findAll();
        return all.isEmpty() ? Optional.empty() : Optional.of(all.getFirst());
    }

    @Transactional
    public boolean isAnyTotpEnabled() {
        return users.findAll().stream().anyMatch(AppUser::totpEnabled);
    }

    @Transactional
    public PasswordResult verifyPassword(String username, char[] password, String clientAddress,
            Optional<ProxyIdentity> proxy) {
        Instant now = clock.instant();
        String safeUser = username == null ? "" : username.strip();
        char[] attempt = password == null ? new char[0] : password;
        Optional<AppUser> found = safeUser.isEmpty() ? Optional.empty() : users.findByUsername(safeUser);
        if (found.isEmpty()) {
            hasher.verify(attempt, dummyHash());
            audit.record(safeUser.isEmpty() ? "unknown" : safeUser, AuditEvent.UNVERIFIED, "LOGIN_FAILED",
                    signInTarget("password", proxy), "FAILURE", clientAddress);
            pauseAfterFailure();
            return PasswordResult.failed();
        }
        AppUser user = found.get();
        boolean matched = hasher.verify(attempt, user.passwordHash());
        if (refusedByProxyBinding(user, "password", clientAddress, proxy)) {
            return PasswordResult.failed();
        }
        if (user.isLocked(now)) {
            audit.record(user.username(), "web", "LOGIN_LOCKED", signInTarget("password", proxy), "DENIED",
                    clientAddress);
            pauseAfterFailure();
            return PasswordResult.failed();
        }
        if (user.totpEnabled()) {
            return verifyPasswordOfTotpUser(user, matched, clientAddress, proxy);
        }
        if (!matched) {
            recordFailure(user, now, "LOGIN_FAILED", signInTarget("password", proxy), clientAddress);
            return PasswordResult.failed();
        }
        AppUser updated = users.save(user.withLoginSucceeded(null, now));
        if (config.totp().required()) {
            audit.record(updated.username(), "web", "LOGIN_SUCCESS",
                    signInTarget("totp-enrolment-required", proxy), "SUCCESS", clientAddress);
            return PasswordResult.enrolmentRequired(updated);
        }
        audit.record(updated.username(), "web", "LOGIN_SUCCESS", signInTarget("password", proxy), "SUCCESS",
                clientAddress);
        return PasswordResult.authenticated(updated);
    }

    /**
     * Refuses a proxy identity that does not belong to the user. Nothing is counted against the account, so another
     * allowed identity cannot lock it, and the answer does not depend on whether the password was right.
     */
    private boolean refusedByProxyBinding(AppUser user, String method, String clientAddress,
            Optional<ProxyIdentity> proxy) {
        boolean mismatch = proxy.isPresent() && proxyBinding.boundEmail(user)
                .filter(expected -> !proxy.get().hasEmail(expected))
                .isPresent();
        if (mismatch) {
            audit.record(user.username(), "web", "LOGIN_PROXY_MISMATCH", signInTarget(method, proxy), "DENIED",
                    clientAddress);
            pauseAfterFailure();
        }
        return mismatch;
    }

    private static String signInTarget(String method, Optional<ProxyIdentity> proxy) {
        return proxy.map(identity -> method + " proxy=" + identity.label()).orElse(method);
    }

    private PasswordResult verifyPasswordOfTotpUser(AppUser user, boolean matched, String clientAddress,
            Optional<ProxyIdentity> proxy) {
        FailureWindowLimiter.Limit limit = lockoutLimit();
        FailureWindowLimiter.Key key = new FailureWindowLimiter.Key(PASSWORD_SCOPE, user.username(), clientAddress);
        if (throttle.isBlocked(key, limit)) {
            audit.record(user.username(), "web", "LOGIN_LOCKED", signInTarget("password", proxy), "DENIED",
                    clientAddress);
            pauseAfterFailure();
            return PasswordResult.failed();
        }
        if (!matched) {
            int failures = throttle.recordFailure(key, limit);
            String action = failures >= limit.maxFailures() ? "LOGIN_LOCKED" : "LOGIN_FAILED";
            audit.record(user.username(), "web", action, signInTarget("password", proxy), "FAILURE", clientAddress);
            pauseAfterFailure();
            return PasswordResult.failed();
        }
        throttle.reset(key);
        return PasswordResult.totpRequired(user);
    }

    private FailureWindowLimiter.Limit lockoutLimit() {
        return new FailureWindowLimiter.Limit(config.lockout().maxAttempts(), config.lockout().duration());
    }

    public byte[] newTotpSecret() {
        return TotpCodec.generateSecret(random);
    }

    public TotpEnrolment describeTotpEnrolment(String username, byte[] secret) {
        String base32 = TotpCodec.encodeBase32(secret);
        String uri = TotpCodec.otpauthUri(config.totp().issuer(), username, base32);
        return new TotpEnrolment(base32, uri, QrSvgGenerator.toSvg(uri));
    }

    @Transactional
    public void recordTotpReplacementStarted(UUID userId, String clientAddress) {
        users.findById(userId).ifPresent(user -> audit.record(user.username(), "web", "TOTP_ENROLMENT_STARTED",
                "totp-replacement", "SUCCESS", clientAddress));
    }

    @Transactional
    public Optional<TotpEnrolmentConfirmation> confirmTotpEnrolment(UUID userId, byte[] pendingSecret, String code,
            String clientAddress) {
        AppUser user = users.findById(userId)
                .orElseThrow(() -> new IllegalStateException("Unknown user: " + userId));
        Instant now = clock.instant();
        OptionalLong matchedStep = TotpCodec.verify(pendingSecret, code, now, null);
        if (matchedStep.isEmpty()) {
            audit.record(user.username(), "web", "TOTP_ENROLMENT_FAILED", "totp", "FAILURE", clientAddress);
            return Optional.empty();
        }
        boolean replacing = user.totpEnabled();
        KeyProvider.Sealed sealed;
        try {
            sealed = keyProvider.encrypt(pendingSecret, aad(user.id()));
        } catch (KeyProviderCryptoException failure) {
            throw new IllegalStateException("Failed to encrypt TOTP secret", failure);
        }
        AppUser updated = users.save(user.withConfirmedTotpSecret(keyProvider.providerId(), sealed.ciphertext(),
                sealed.nonce(), sealed.keyVersion(), matchedStep.getAsLong(), now));
        recoveryCodes.deleteByUserId(user.id());
        List<String> plaintextCodes = new ArrayList<>(RECOVERY_CODE_COUNT);
        for (int i = 0; i < RECOVERY_CODE_COUNT; i++) {
            String plain = generateRecoveryCode();
            plaintextCodes.add(plain);
            String normalized = normalizeRecoveryCode(plain);
            char[] chars = normalized.toCharArray();
            try {
                String hashed = hasher.hash(chars);
                recoveryCodes.save(new RecoveryCode(UUID.randomUUID(), user.id(), hashed, null, now));
            } finally {
                Arrays.fill(chars, '\0');
            }
        }
        audit.record(updated.username(), "web", replacing ? "TOTP_REPLACED" : "TOTP_ENROLLED", "totp", "SUCCESS",
                clientAddress);
        return Optional.of(new TotpEnrolmentConfirmation(List.copyOf(plaintextCodes), updated.sessionVersion()));
    }

    @Transactional
    public Optional<AppUser> verifySecondFactor(UUID userId, String submittedCode, String clientAddress,
            Optional<ProxyIdentity> proxy) {
        Optional<AppUser> found = users.findById(userId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        AppUser user = found.get();
        Instant now = clock.instant();
        if (refusedByProxyBinding(user, "totp", clientAddress, proxy)) {
            return Optional.empty();
        }
        if (!user.totpEnabled() || user.totpSecretEnc() == null || user.isLocked(now)) {
            audit.record(user.username(), "web", user.isLocked(now) ? "LOGIN_LOCKED" : "LOGIN_TOTP_FAILED",
                    signInTarget("totp", proxy), "DENIED", clientAddress);
            return Optional.empty();
        }
        byte[] secret = decryptTotpSecret(user);
        try {
            OptionalLong matchedStep = TotpCodec.verify(secret, submittedCode, now, user.totpLastStep());
            if (matchedStep.isPresent()) {
                AppUser updated = users.save(user.withLoginSucceeded(matchedStep.getAsLong(), now));
                audit.record(updated.username(), "web", "LOGIN_SUCCESS", signInTarget("totp", proxy), "SUCCESS",
                        clientAddress);
                return Optional.of(updated);
            }
        } finally {
            Arrays.fill(secret, (byte) 0);
        }

        if (consumeRecoveryCode(user, submittedCode, now)) {
            AppUser updated = users.save(user.withLoginSucceeded(null, now));
            audit.record(updated.username(), "web", "LOGIN_SUCCESS", signInTarget("recovery-code", proxy), "SUCCESS",
                    clientAddress);
            return Optional.of(updated);
        }

        recordFailure(user, now, "LOGIN_TOTP_FAILED", signInTarget("totp", proxy), clientAddress);
        return Optional.empty();
    }

    @Transactional
    public boolean verifyStepUpCode(UUID userId, String code, String actor, String actorType, String clientAddress) {
        return verifyStepUp(userId, code, actor, actorType, clientAddress, false);
    }

    @Transactional
    public boolean verifyWebStepUpCode(UUID userId, String code, String actor, String clientAddress) {
        return verifyStepUp(userId, code, actor, "web", clientAddress, true);
    }

    private boolean verifyStepUp(UUID userId, String code, String actor, String actorType, String clientAddress,
            boolean allowRecoveryCode) {
        Optional<AppUser> found = users.findById(userId);
        if (found.isEmpty()) {
            return false;
        }
        AppUser user = found.get();
        Instant now = clock.instant();
        if (!user.totpEnabled() || user.totpSecretEnc() == null || user.isLocked(now)) {
            audit.record(actor, actorType, "STEP_UP_FAILED", "totp", "DENIED", clientAddress);
            return false;
        }
        byte[] secret = decryptTotpSecret(user);
        try {
            OptionalLong matchedStep = TotpCodec.verify(secret, code, now, user.totpLastStep());
            if (matchedStep.isPresent()) {
                users.save(user.withTotpLastStep(matchedStep.getAsLong(), now));
                audit.record(actor, actorType, "STEP_UP_VERIFIED", "totp", "SUCCESS", clientAddress);
                return true;
            }
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
        if (allowRecoveryCode && consumeRecoveryCode(user, code, now)) {
            users.save(user.withLoginSucceeded(null, now));
            audit.record(actor, actorType, "STEP_UP_VERIFIED", "recovery-code", "SUCCESS", clientAddress);
            return true;
        }
        recordFailure(user, now, "STEP_UP_FAILED", "totp", clientAddress);
        return false;
    }

    private boolean consumeRecoveryCode(AppUser user, String submitted, Instant now) {
        if (submitted == null || submitted.isBlank()) {
            return false;
        }
        char[] candidate = normalizeRecoveryCode(submitted).toCharArray();
        try {
            for (RecoveryCode rc : recoveryCodes.findUnusedByUserId(user.id())) {
                if (hasher.verify(candidate, rc.codeHash())) {
                    recoveryCodes.save(rc.markUsed(now));
                    return true;
                }
            }
            return false;
        } finally {
            Arrays.fill(candidate, '\0');
        }
    }

    @Transactional
    public boolean verifyRestStepUpCode(UUID userId, String code, String credential, String actor, String actorType,
            String clientAddress) {
        Optional<AppUser> found = users.findById(userId);
        if (found.isEmpty()) {
            return false;
        }
        AppUser user = found.get();
        Instant now = clock.instant();
        if (!user.totpEnabled() || user.totpSecretEnc() == null) {
            audit.record(actor, actorType, "STEP_UP_FAILED", "totp", "DENIED", clientAddress);
            return false;
        }
        FailureWindowLimiter.Limit limit = lockoutLimit();
        FailureWindowLimiter.Key key = new FailureWindowLimiter.Key(STEP_UP_SCOPE, credential, null);
        OptionalLong matchedStep = matchTotp(user, code, now);
        if (throttle.isBlocked(key, limit)) {
            audit.record(actor, actorType, "STEP_UP_FAILED", "totp", "DENIED", clientAddress);
            pauseAfterFailure();
            return false;
        }
        if (matchedStep.isPresent()) {
            users.save(user.withTotpStepUsed(matchedStep.getAsLong(), now));
            throttle.reset(key);
            audit.record(actor, actorType, "STEP_UP_VERIFIED", "totp", "SUCCESS", clientAddress);
            return true;
        }
        throttle.recordFailure(key, limit);
        audit.record(actor, actorType, "STEP_UP_FAILED", "totp", "FAILURE", clientAddress);
        pauseAfterFailure();
        return false;
    }

    private OptionalLong matchTotp(AppUser user, String code, Instant now) {
        byte[] secret = decryptTotpSecret(user);
        try {
            return TotpCodec.verify(secret, code, now, user.totpLastStep());
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }

    /**
     * Ends every web session of the user. Sessions carry the {@code session_version} they were issued with, so a
     * copied cookie stops working as soon as the version moves on.
     */
    @Transactional
    public void revokeWebSessions(UUID userId) {
        users.findById(userId).ifPresent(user -> users.save(user.withIncrementedSessionVersion(clock.instant())));
    }

    @Transactional
    public void signOutEverywhere(UUID userId, String actor, String clientAddress) {
        users.findById(userId).ifPresent(user -> {
            users.save(user.withIncrementedSessionVersion(clock.instant()));
            audit.record(actor, "web", "SIGN_OUT_EVERYWHERE", user.username(), "SUCCESS", clientAddress);
        });
    }

    @Transactional
    public int reencryptTotpSecrets() {
        String activeProvider = keyProvider.providerId();
        int activeVersion = keyProvider.activeVersion();
        int count = 0;
        Instant now = clock.instant();
        for (AppUser user : users.findAll()) {
            if (needsMigration(user, null, activeProvider, activeVersion)) {
                reencryptOneTotpSecret(user, now);
                count++;
            }
        }
        return count;
    }

    public int migrateTotpSecrets(String sourceProvider) {
        String activeProvider = keyProvider.providerId();
        int activeVersion = keyProvider.activeVersion();
        int count = 0;
        for (AppUser user : users.findAll()) {
            if (needsMigration(user, sourceProvider, activeProvider, activeVersion)) {
                migrateOneTotpSecret(user);
                count++;
            }
        }
        return count;
    }

    public long countTotpSecretsNeedingMigration(String sourceProvider) {
        String activeProvider = keyProvider.providerId();
        int activeVersion = keyProvider.activeVersion();
        return users.findAll().stream()
                .filter(user -> needsMigration(user, sourceProvider, activeProvider, activeVersion))
                .count();
    }

    @Transactional(TxType.REQUIRES_NEW)
    void migrateOneTotpSecret(AppUser user) {
        reencryptOneTotpSecret(user, clock.instant());
    }

    private void reencryptOneTotpSecret(AppUser user, Instant now) {
        byte[] secret = decryptTotpSecret(user);
        try {
            KeyProvider.Sealed sealed = keyProvider.encrypt(secret, aad(user.id()));
            users.save(user.withReencryptedTotpSecret(keyProvider.providerId(), sealed.ciphertext(), sealed.nonce(),
                    sealed.keyVersion(), now));
        } catch (KeyProviderCryptoException failure) {
            throw new IllegalStateException("Failed to re-encrypt TOTP secret for user " + user.id(), failure);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }

    private static boolean needsMigration(AppUser user, String sourceProvider, String targetProvider,
            int targetKeyVersion) {
        if (user.totpSecretEnc() == null || user.totpKeyVersion() == null) {
            return false;
        }
        String currentProvider = user.totpProvider() == null || user.totpProvider().isBlank()
                ? ConfigKeyProvider.PROVIDER_ID
                : user.totpProvider();
        if (sourceProvider != null && !sourceProvider.isBlank()) {
            if (!sourceProvider.equals(currentProvider)) {
                return false;
            }
            return !targetProvider.equals(currentProvider) || user.totpKeyVersion() != targetKeyVersion;
        }
        return !targetProvider.equals(currentProvider) || user.totpKeyVersion() != targetKeyVersion;
    }

    private void recordFailure(AppUser user, Instant now, String action, String target, String clientAddress) {
        boolean lockExpired = user.lockedUntil() != null && !user.isLocked(now);
        int nextAttempts = (lockExpired ? 0 : user.failedAttempts()) + 1;
        int maxAttempts = Math.max(1, config.lockout().maxAttempts());
        Instant lockedUntil = nextAttempts >= maxAttempts ? now.plus(config.lockout().duration()) : null;
        users.save(user.withFailedAttempt(nextAttempts, lockedUntil, now));
        audit.record(user.username(), "web", lockedUntil != null ? "LOGIN_LOCKED" : action, target, "FAILURE",
                clientAddress);
        pauseAfterFailure();
    }

    static Duration failureDelay(Duration base) {
        if (base == null || base.isZero() || base.isNegative()) {
            return Duration.ZERO;
        }
        return base.compareTo(MAX_LOCKOUT_DELAY) > 0 ? MAX_LOCKOUT_DELAY : base;
    }

    private void pauseAfterFailure() {
        long millis = failureDelay(config.lockout().baseDelay()).toMillis();
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private byte[] decryptTotpSecret(AppUser user) {
        String providerId = user.totpProvider() == null || user.totpProvider().isBlank()
                ? ConfigKeyProvider.PROVIDER_ID
                : user.totpProvider();
        KeyProvider provider = keyProviderLookup.require(providerId);
        byte[] nonce = user.totpSecretNonce() != null ? user.totpSecretNonce() : new byte[0];
        try {
            return provider.decrypt(user.totpKeyVersion(), user.totpSecretEnc(), nonce, aad(user.id()));
        } catch (KeyProviderCryptoException failure) {
            throw new IllegalStateException("Failed to decrypt TOTP secret", failure);
        }
    }

    private static byte[] aad(UUID userId) {
        return ("app_user:" + userId + ":totp_secret").getBytes(StandardCharsets.UTF_8);
    }

    private String generateRecoveryCode() {
        StringBuilder code = new StringBuilder(14);
        for (int i = 0; i < 12; i++) {
            if (i == 4 || i == 8) {
                code.append('-');
            }
            code.append(RECOVERY_ALPHABET[random.nextInt(RECOVERY_ALPHABET.length)]);
        }
        return code.toString();
    }

    private static String normalizeRecoveryCode(String raw) {
        return raw.toUpperCase(Locale.ROOT).replace("-", "").replace(" ", "").strip();
    }

    private String dummyHash() {
        String existing = dummyPasswordHash;
        if (existing != null) {
            return existing;
        }
        Optional<AppUser> primary = findPrimaryUser();
        if (primary.isPresent()) {
            dummyPasswordHash = primary.get().passwordHash();
            return dummyPasswordHash;
        }
        char[] dummy = "dummy-password-for-constant-time-check".toCharArray();
        try {
            String computed = hasher.hash(dummy);
            dummyPasswordHash = computed;
            return computed;
        } finally {
            Arrays.fill(dummy, '\0');
        }
    }

    public enum PasswordOutcome {
        FAILED,
        TOTP_REQUIRED,
        ENROLMENT_REQUIRED,
        AUTHENTICATED
    }

    public record PasswordResult(PasswordOutcome outcome, AppUser user) {

        static PasswordResult failed() {
            return new PasswordResult(PasswordOutcome.FAILED, null);
        }

        static PasswordResult totpRequired(AppUser user) {
            return new PasswordResult(PasswordOutcome.TOTP_REQUIRED, user);
        }

        static PasswordResult enrolmentRequired(AppUser user) {
            return new PasswordResult(PasswordOutcome.ENROLMENT_REQUIRED, user);
        }

        static PasswordResult authenticated(AppUser user) {
            return new PasswordResult(PasswordOutcome.AUTHENTICATED, user);
        }
    }

    public record TotpEnrolment(String base32Secret, String otpauthUri, String qrSvg) {
    }

    public record TotpEnrolmentConfirmation(List<String> recoveryCodes, int sessionVersion) {
    }
}
