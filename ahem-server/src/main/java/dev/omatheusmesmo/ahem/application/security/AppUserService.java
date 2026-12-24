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
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.KeyProvider;
import dev.omatheusmesmo.ahem.application.port.PasswordHashBusyException;
import dev.omatheusmesmo.ahem.application.port.PasswordHasher;
import dev.omatheusmesmo.ahem.application.port.ProxyIdentityBinding;
import dev.omatheusmesmo.ahem.application.port.RecoveryCodeRepository;
import dev.omatheusmesmo.ahem.application.security.proxy.ProxyIdentity;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.application.vault.ConfigKeyProvider;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderCryptoException;
import dev.omatheusmesmo.ahem.application.vault.KeyProviderLookup;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.AuditEvent;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.PasskeyAssertionAnswer;
import dev.omatheusmesmo.ahem.domain.RecoveryCode;
import dev.omatheusmesmo.ahem.domain.UserAccount;
import dev.omatheusmesmo.ahem.password.PasswordPolicy;
import dev.omatheusmesmo.ahem.password.PasswordRejectedException;
import io.quarkus.narayana.jta.QuarkusTransaction;

@ApplicationScoped
public class AppUserService {

    public static final int RECOVERY_CODE_COUNT = 10;
    static final String PASSWORD_SCOPE = "password";
    static final String STEP_UP_SCOPE = "rest-step-up";
    static final String PASSWORD_CHANGE_SCOPE = "password-change";
    private static final char[] RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final Pattern RECOVERY_CODE_SHAPE = Pattern.compile("[A-HJ-NP-Z2-9]{12}");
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
    private final PasswordPolicy passwordPolicy;
    private final PasskeyService passkeys;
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
            PasswordPolicy passwordPolicy,
            PasskeyService passkeys,
            Clock clock) {
        this.passkeys = passkeys;
        this.passwordPolicy = passwordPolicy;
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
     * Makes sure the bootstrap administrator exists. It owns everything created before users existed, so a
     * deployment without a configured password gets one whose password matches nothing. A configured hash is
     * adopted only while the administrator has no password; the configuration is ignored after that.
     */
    @AcrossOwners
    @Transactional
    public void ensureBootstrapAdmin(String username, String passwordHash, String email) {
        String configuredHash = passwordHash == null || passwordHash.isBlank() ? null : passwordHash.strip();
        if (configuredHash != null && !hasher.isValidPhcHash(configuredHash)) {
            throw new IllegalStateException("ahem.admin.password-hash is not a valid Argon2id PHC hash"
                    + " ($argon2id$v=19$m=...,t=...,p=...$<salt>$<hash>) with at least a 16-byte salt and"
                    + " 32-byte hash. In a Compose .env file the value needs single quotes.");
        }
        Instant now = clock.instant();
        String name = username == null || username.isBlank() ? "admin" : username.strip();
        Optional<AppUser> existing = users.findBootstrapAdmin();
        if (existing.isEmpty()) {
            if (!users.isEmpty()) {
                return;
            }
            existing = Optional.of(users.save(new AppUser(UUID.randomUUID(), name, AppUser.NO_PASSWORD, null, null,
                    null, null, false, null, 1, 0, null, now, now, UserAccount.bootstrapAdministrator(null))));
        }
        AppUser admin = existing.get();
        if (!admin.hasUsablePassword() && configuredHash != null) {
            String adopted = admin.username().equalsIgnoreCase(name) || !users.isUsernameTaken(name)
                    ? name
                    : admin.username();
            admin = users.save(admin.withPassword(adopted, configuredHash, now));
        }
        if (admin.account().email() == null && email != null && !email.isBlank()
                && users.findByEmail(email.strip()).isEmpty()) {
            users.save(admin.withAccount(admin.account().withEmail(email.strip()), now));
        }
    }

    @Transactional
    public Optional<AppUser> findById(UUID id) {
        return users.findById(id);
    }

    @Transactional
    public Optional<AppUser> bootstrapAdmin() {
        return users.findBootstrapAdmin();
    }

    @AcrossOwners
    @Transactional
    public PasswordResult verifyPassword(String username, char[] password, String clientAddress,
            Optional<ProxyIdentity> proxy) {
        Instant now = clock.instant();
        String safeUser = username == null ? "" : username.strip();
        char[] attempt = password == null ? new char[0] : password;
        Optional<AppUser> found = safeUser.isEmpty() ? Optional.empty() : users.findByUsername(safeUser);
        if (found.isEmpty()) {
            hasher.verify(attempt, dummyHash());
            audit.recordFor(null, safeUser.isEmpty() ? "unknown" : safeUser, AuditEvent.UNVERIFIED, "LOGIN_FAILED",
                    signInTarget("password", proxy), "FAILURE", clientAddress);
            pauseAfterFailure();
            return PasswordResult.failed();
        }
        AppUser user = found.get();
        if (!user.isActive() || !user.hasUsablePassword()) {
            hasher.verify(attempt, dummyHash());
            audit.recordFor(user.id(), user.username(), "web", "LOGIN_FAILED", signInTarget("password", proxy), "DENIED",
                    clientAddress);
            pauseAfterFailure();
            return PasswordResult.failed();
        }
        boolean matched = hasher.verify(attempt, user.passwordHash());
        if (refusedByProxyBinding(user, "password", clientAddress, proxy)) {
            return PasswordResult.failed();
        }
        if (user.isLocked(now)) {
            audit.recordFor(user.id(), user.username(), "web", "LOGIN_LOCKED", signInTarget("password", proxy), "DENIED",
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
            audit.recordFor(updated.id(), updated.username(), "web", "LOGIN_SUCCESS",
                    signInTarget("totp-enrolment-required", proxy), "SUCCESS", clientAddress);
            return PasswordResult.enrolmentRequired(updated);
        }
        audit.recordFor(updated.id(), updated.username(), "web", "LOGIN_SUCCESS", signInTarget("password", proxy), "SUCCESS",
                clientAddress);
        return PasswordResult.authenticated(updated);
    }

    /**
     * Refuses a proxy identity that does not belong to the user. Nothing is counted against the account, so another
     * allowed identity cannot lock it, and the answer does not depend on whether the password was right.
     */
    private boolean refusedByProxyBinding(AppUser user, String method, String clientAddress,
            Optional<ProxyIdentity> proxy) {
        boolean mismatch = proxy.isPresent() && !mayActAs(proxy.get(), user);
        if (mismatch) {
            audit.recordFor(user.id(), user.username(), "web", "LOGIN_PROXY_MISMATCH", signInTarget(method, proxy),
                    "DENIED", clientAddress);
            pauseAfterFailure();
        }
        return mismatch;
    }

    /**
     * A bound user needs the identity with the bound address. Whether bound or not, nobody signs in as one user with
     * the identity of another.
     */
    private boolean mayActAs(ProxyIdentity identity, AppUser user) {
        boolean meetsBinding = proxyBinding.boundEmail(user).map(identity::hasEmail).orElse(true);
        return meetsBinding && identity.email()
                .flatMap(users::findByEmail)
                .map(owner -> owner.id().equals(user.id()))
                .orElse(true);
    }

    private static String signInTarget(String method, Optional<ProxyIdentity> proxy) {
        return proxy.map(identity -> method + " proxy=" + identity.label()).orElse(method);
    }

    private PasswordResult verifyPasswordOfTotpUser(AppUser user, boolean matched, String clientAddress,
            Optional<ProxyIdentity> proxy) {
        FailureWindowLimiter.Limit limit = lockoutLimit();
        FailureWindowLimiter.Key key = new FailureWindowLimiter.Key(PASSWORD_SCOPE, user.username(), clientAddress);
        if (throttle.isBlocked(key, limit)) {
            audit.recordFor(user.id(), user.username(), "web", "LOGIN_LOCKED", signInTarget("password", proxy), "DENIED",
                    clientAddress);
            pauseAfterFailure();
            return PasswordResult.failed();
        }
        if (!matched) {
            int failures = throttle.recordFailure(key, limit);
            String action = failures >= limit.maxFailures() ? "LOGIN_LOCKED" : "LOGIN_FAILED";
            audit.recordFor(user.id(), user.username(), "web", action, signInTarget("password", proxy), "FAILURE",
                    clientAddress);
            pauseAfterFailure();
            return PasswordResult.failed();
        }
        throttle.reset(key);
        return PasswordResult.totpRequired(user);
    }

    private FailureWindowLimiter.Limit lockoutLimit() {
        return new FailureWindowLimiter.Limit(config.lockout().maxAttempts(), config.lockout().duration());
    }

    /**
     * Changes the password of a signed-in caller, who has to know the current one. Web sessions of the user end.
     */
    @Transactional
    public void changePassword(UUID userId, char[] current, char[] replacement, String actor, String actorType,
            String clientAddress) {
        AppUser user = users.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("There is no such user"));
        FailureWindowLimiter.Limit limit = lockoutLimit();
        FailureWindowLimiter.Key key = new FailureWindowLimiter.Key(PASSWORD_CHANGE_SCOPE, userId.toString(), null);
        boolean matched = user.hasUsablePassword() && hasher.verify(current, user.passwordHash());
        if (throttle.isBlocked(key, limit) || !matched) {
            throttle.recordFailure(key, limit);
            audit.recordFor(user.id(), actor, actorType, "PASSWORD_CHANGE_FAILED", "password", "FAILURE",
                    clientAddress);
            pauseAfterFailure();
            throw new DomainException("The current password was not accepted");
        }
        throttle.reset(key);
        try {
            passwordPolicy.check(replacement, user.username());
        } catch (PasswordRejectedException rejected) {
            throw new DomainException(rejected.getMessage());
        }
        users.save(user.withPassword(user.username(), hasher.hash(replacement), clock.instant()));
        audit.recordInCurrentTransaction(actor, actorType, "PASSWORD_CHANGED", user.id().toString(), "SUCCESS",
                clientAddress);
    }

    /**
     * Stores a user who has just proved the second factor, and returns their recovery codes. Runs in the
     * transaction of the caller.
     */
    @Transactional(TxType.MANDATORY)
    public List<String> createEnrolledUser(UUID id, String username, String passwordHash, UserAccount account,
            byte[] totpSecret, long acceptedStep) {
        Instant now = clock.instant();
        KeyProvider.Sealed sealed = seal(id, totpSecret);
        users.save(new AppUser(id, username, passwordHash, keyProvider.providerId(), sealed.ciphertext(),
                sealed.nonce(), sealed.keyVersion(), true, acceptedStep, 1, 0, null, now, now, account));
        return issueRecoveryCodes(id, now);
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
        users.findById(userId).ifPresent(user -> audit.recordFor(userId, user.username(), "web", "TOTP_ENROLMENT_STARTED",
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
        KeyProvider.Sealed sealed = seal(user.id(), pendingSecret);
        AppUser updated = users.save(user.withConfirmedTotpSecret(keyProvider.providerId(), sealed.ciphertext(),
                sealed.nonce(), sealed.keyVersion(), matchedStep.getAsLong(), now));
        List<String> plaintextCodes = issueRecoveryCodes(user.id(), now);
        audit.record(updated.username(), "web", replacing ? "TOTP_REPLACED" : "TOTP_ENROLLED", "totp", "SUCCESS",
                clientAddress);
        return Optional.of(new TotpEnrolmentConfirmation(plaintextCodes, updated.sessionVersion()));
    }

    private KeyProvider.Sealed seal(UUID userId, byte[] totpSecret) {
        try {
            return keyProvider.encrypt(totpSecret, aad(userId));
        } catch (KeyProviderCryptoException failure) {
            throw new IllegalStateException("Failed to encrypt TOTP secret", failure);
        }
    }

    private List<String> issueRecoveryCodes(UUID userId, Instant now) {
        recoveryCodes.deleteByUserId(userId);
        List<String> plaintextCodes = new ArrayList<>(RECOVERY_CODE_COUNT);
        for (int i = 0; i < RECOVERY_CODE_COUNT; i++) {
            String plain = generateRecoveryCode();
            plaintextCodes.add(plain);
            char[] chars = normalizeRecoveryCode(plain).toCharArray();
            try {
                recoveryCodes.save(new RecoveryCode(UUID.randomUUID(), userId, hasher.hash(chars), null, now));
            } finally {
                Arrays.fill(chars, '\0');
            }
        }
        return List.copyOf(plaintextCodes);
    }

    @AcrossOwners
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
        if (!user.isActive() || !user.totpEnabled() || user.totpSecretEnc() == null || user.isLocked(now)) {
            audit.recordFor(user.id(), user.username(), "web",
                    user.isLocked(now) ? "LOGIN_LOCKED" : "LOGIN_TOTP_FAILED", signInTarget("totp", proxy), "DENIED",
                    clientAddress);
            return Optional.empty();
        }
        OptionalLong matchedStep = matchSignInCode(user, submittedCode, now);
        if (matchedStep.isPresent()) {
            AppUser updated = users.save(user.withLoginSucceeded(matchedStep.getAsLong(), now));
            audit.recordFor(updated.id(), updated.username(), "web", "LOGIN_SUCCESS", signInTarget("totp", proxy),
                    "SUCCESS", clientAddress);
            return Optional.of(updated);
        }

        if (consumeRecoveryCode(user, submittedCode, now)) {
            AppUser updated = users.save(user.withLoginSucceeded(null, now));
            audit.recordFor(updated.id(), updated.username(), "web", "LOGIN_SUCCESS", signInTarget("recovery-code", proxy),
                    "SUCCESS",
                    clientAddress);
            return Optional.of(updated);
        }

        recordFailure(user, now, "LOGIN_TOTP_FAILED", signInTarget("totp", proxy), clientAddress);
        return Optional.empty();
    }

    /**
     * The passkey alternative to {@link #verifySecondFactor}, after the password step and with the same checks.
     * An empty answer counts as a wrong one. The assertion is verified between the two transactions, so that a
     * refused one cannot roll back the failure that is recorded for it.
     */
    @AcrossOwners
    public Optional<AppUser> verifyPasskeySecondFactor(UUID userId, Optional<PasskeyAssertionAnswer> answer,
            String clientAddress, Optional<ProxyIdentity> proxy) {
        boolean admitted = QuarkusTransaction.requiringNew()
                .call(() -> mayPresentPasskey(userId, clientAddress, proxy));
        if (!admitted) {
            return Optional.empty();
        }
        boolean accepted = isAccepted(userId, answer);
        return QuarkusTransaction.requiringNew().call(() -> users.findById(userId).flatMap(user -> {
            Instant now = clock.instant();
            if (!accepted) {
                recordFailure(user, now, "LOGIN_TOTP_FAILED", signInTarget("passkey", proxy), clientAddress);
                return Optional.empty();
            }
            AppUser updated = users.save(user.withLoginSucceeded(null, now));
            audit.recordFor(updated.id(), updated.username(), "web", "LOGIN_SUCCESS", signInTarget("passkey", proxy),
                    "SUCCESS", clientAddress);
            return Optional.of(updated);
        }));
    }

    private boolean mayPresentPasskey(UUID userId, String clientAddress, Optional<ProxyIdentity> proxy) {
        Optional<AppUser> found = users.findById(userId);
        if (found.isEmpty() || refusedByProxyBinding(found.get(), "passkey", clientAddress, proxy)) {
            return false;
        }
        AppUser user = found.get();
        Instant now = clock.instant();
        if (!user.isActive() || !user.totpEnabled() || user.isLocked(now)) {
            audit.recordFor(user.id(), user.username(), "web",
                    user.isLocked(now) ? "LOGIN_LOCKED" : "LOGIN_TOTP_FAILED", signInTarget("passkey", proxy),
                    "DENIED", clientAddress);
            return false;
        }
        return true;
    }

    /** The passkey alternative to {@link #verifyWebStepUpCode}. The REST step-up takes a code only. */
    public boolean verifyWebPasskeyStepUp(UUID userId, Optional<PasskeyAssertionAnswer> answer, String actor,
            String clientAddress) {
        boolean admitted = QuarkusTransaction.requiringNew().call(() -> {
            boolean eligible = users.findById(userId)
                    .filter(user -> user.totpEnabled() && !user.isLocked(clock.instant()))
                    .isPresent();
            if (!eligible) {
                audit.record(actor, "web", "STEP_UP_FAILED", "passkey", "DENIED", clientAddress);
            }
            return eligible;
        });
        if (!admitted) {
            return false;
        }
        boolean accepted = isAccepted(userId, answer);
        return QuarkusTransaction.requiringNew().call(() -> users.findById(userId).map(user -> {
            Instant now = clock.instant();
            if (!accepted) {
                recordFailure(user, now, "STEP_UP_FAILED", "passkey", clientAddress);
                return false;
            }
            users.save(user.withLoginSucceeded(null, now));
            audit.record(actor, "web", "STEP_UP_VERIFIED", "passkey", "SUCCESS", clientAddress);
            return true;
        }).orElse(false));
    }

    private boolean isAccepted(UUID userId, Optional<PasskeyAssertionAnswer> answer) {
        if (answer.isEmpty()) {
            return false;
        }
        try {
            passkeys.verify(userId, answer.get());
            return true;
        } catch (DomainException refused) {
            return false;
        }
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
        OptionalLong matchedStep = matchSignInCode(user, code, now);
        if (matchedStep.isPresent()) {
            users.save(user.withTotpLastStep(matchedStep.getAsLong(), now));
            audit.record(actor, actorType, "STEP_UP_VERIFIED", "totp", "SUCCESS", clientAddress);
            return true;
        }
        if (allowRecoveryCode && consumeRecoveryCode(user, code, now)) {
            users.save(user.withLoginSucceeded(null, now));
            audit.record(actor, actorType, "STEP_UP_VERIFIED", "recovery-code", "SUCCESS", clientAddress);
            return true;
        }
        recordFailure(user, now, "STEP_UP_FAILED", "totp", clientAddress);
        return false;
    }

    /**
     * Only input shaped like a recovery code is hashed, so that a mistyped TOTP code costs no Argon2 work. A busy
     * hasher leaves the code unverified, which the caller counts as a failed attempt: a second factor that could
     * not be checked must not be a free guess.
     */
    private boolean consumeRecoveryCode(AppUser user, String submitted, Instant now) {
        if (submitted == null) {
            return false;
        }
        String normalized = normalizeRecoveryCode(submitted);
        if (!RECOVERY_CODE_SHAPE.matcher(normalized).matches()) {
            return false;
        }
        char[] candidate = normalized.toCharArray();
        try {
            for (RecoveryCode rc : recoveryCodes.findUnusedByUserId(user.id())) {
                if (hasher.verify(candidate, rc.codeHash())) {
                    recoveryCodes.save(rc.markUsed(now));
                    return true;
                }
            }
            return false;
        } catch (PasswordHashBusyException busy) {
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
        if (!user.totpEnabled() || user.totpSecretEnc() == null || users.isPasskeyOnly(userId)) {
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

    /** Whether no TOTP code of this user is accepted any more, at sign-in or step-up. */
    @Transactional
    public boolean isPasskeyOnly(UUID userId) {
        return users.isPasskeyOnly(userId);
    }

    /** Empty while passkey only is on: the secret stays stored and is not even read. */
    private OptionalLong matchSignInCode(AppUser user, String code, Instant now) {
        return users.isPasskeyOnly(user.id()) ? OptionalLong.empty() : matchTotp(user, code, now);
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
    public void signOutEverywhere(UUID userId, String actor, String clientAddress) {
        users.findById(userId).ifPresent(user -> {
            users.save(user.withIncrementedSessionVersion(clock.instant()));
            audit.recordFor(userId, actor, "web", "SIGN_OUT_EVERYWHERE", user.username(), "SUCCESS", clientAddress);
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
        int maxAttempts = Math.max(1, config.lockout().maxAttempts());
        int attempts = users.countFailedAttempt(user.id(), now, maxAttempts, now.plus(config.lockout().duration()));
        audit.recordFor(user.id(), user.username(), "web", attempts >= maxAttempts ? "LOGIN_LOCKED" : action, target,
                "FAILURE", clientAddress);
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

    /**
     * A hash of a password nobody knows, made with the parameters new passwords get, so that an unknown or
     * disabled user costs as much as a wrong password.
     */
    private String dummyHash() {
        String existing = dummyPasswordHash;
        if (existing != null) {
            return existing;
        }
        char[] dummy = ApiKeySecret.generate(random).toCharArray();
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
