package dev.omatheusmesmo.ahem.application.security;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.DuplicateResourceException;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.InvitationRepository;
import dev.omatheusmesmo.ahem.application.port.PasswordHasher;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Invitation;
import dev.omatheusmesmo.ahem.domain.RejectedFieldException;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.UserAccount;
import dev.omatheusmesmo.ahem.password.PasswordPolicy;
import dev.omatheusmesmo.ahem.password.PasswordRejectedException;
import io.quarkus.runtime.StartupEvent;

/**
 * Invitations are the only way a user comes to exist. No account is stored before the invited person has chosen a
 * password and proved a second factor.
 */
@ApplicationScoped
public class InvitationService {

    static final String TOKEN_PREFIX = "ahmi_";
    public static final String ACCEPT_PATH = "/ui/invitation";
    private static final int TOKEN_BYTES = 32;
    private static final Duration MINIMUM_TTL = Duration.ofMinutes(5);
    private static final Duration MAXIMUM_TTL = Duration.ofDays(30);
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{2,63}");
    private static final Set<String> RESERVED_NAMES = Set.of("anonymous", "unknown", "unverified", "system");
    private static final int MAX_DISPLAY_NAME = 128;

    private final InvitationRepository invitations;
    private final AppUserRepository users;
    private final AppUserService accounts;
    private final PasswordHasher hasher;
    private final PasswordPolicy passwordPolicy;
    private final LockdownService lockdown;
    private final AuditService audit;
    private final InvitationConfig config;
    private final OAuthConfig publicUrl;
    private final WebSecurityConfig security;
    private final Clock clock;
    private final SecureRandom random;

    public InvitationService(InvitationRepository invitations, AppUserRepository users, AppUserService accounts,
            PasswordHasher hasher, PasswordPolicy passwordPolicy, LockdownService lockdown, AuditService audit,
            InvitationConfig config, OAuthConfig publicUrl, WebSecurityConfig security, Clock clock) {
        this.invitations = invitations;
        this.users = users;
        this.accounts = accounts;
        this.hasher = hasher;
        this.passwordPolicy = passwordPolicy;
        this.lockdown = lockdown;
        this.audit = audit;
        this.config = config;
        this.publicUrl = publicUrl;
        this.security = security;
        this.clock = clock;
        this.random = new SecureRandom();
    }

    void onStart(@Observes StartupEvent started) {
        Duration ttl = config.ttl();
        if (ttl.compareTo(MINIMUM_TTL) < 0 || ttl.compareTo(MAXIMUM_TTL) > 0) {
            throw new IllegalStateException("ahem.invitations.ttl (AHEM_INVITATIONS_TTL) is " + ttl
                    + ". Set it between " + MINIMUM_TTL + " and " + MAXIMUM_TTL + ", or remove it to use the default.");
        }
    }

    /**
     * Creates an invitation and revokes the earlier pending ones for the address, so that one link works at a time.
     *
     * @throws SecondFactorRequiredException when a second factor is required and the creator has none, which is
     *         possible for an administrator who only ever used the API
     */
    @Transactional
    public CreatedInvitation create(String email, Role roleCeiling, UUID createdBy, String actor, String actorType,
            String clientAddress) {
        if (!lockdown.tryAllowNewGrant()) {
            throw new LockdownActiveException();
        }
        AppUser creator = users.lockShared(createdBy).filter(AppUser::isActive)
                .orElseThrow(() -> new DomainException("This account cannot create invitations"));
        if (security.totp().required() && !creator.totpEnabled()) {
            throw new SecondFactorRequiredException();
        }
        String address = email.strip();
        if (users.findByEmail(address).isPresent()) {
            throw new DuplicateResourceException("A user with this e-mail address already exists");
        }
        Instant now = clock.instant();
        invitations.revokePendingFor(address, now);
        byte[] entropy = new byte[TOKEN_BYTES];
        random.nextBytes(entropy);
        String token = TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        Invitation invitation = new Invitation(UUID.randomUUID(), address, roleCeiling, hash(token), createdBy, now,
                now.plus(config.ttl()), null, null, null);
        invitations.save(invitation);
        audit.recordInCurrentTransaction(actor, actorType, "INVITATION_CREATED",
                invitation.id() + " " + roleCeiling.roleName(), "SUCCESS", clientAddress);
        return new CreatedInvitation(invitation, link(token));
    }

    @Transactional
    public List<Invitation> list(PageRequest page) {
        return invitations.findPage(page);
    }

    /**
     * Revokes a pending invitation. Revoking one that was already used, revoked or expired changes nothing.
     */
    @Transactional
    public void revoke(UUID id, String actor, String actorType, String clientAddress) {
        invitations.findById(id).orElseThrow(() -> new ResourceNotFoundException("There is no invitation " + id));
        if (invitations.revoke(id, clock.instant())) {
            audit.recordInCurrentTransaction(actor, actorType, "INVITATION_REVOKED", id.toString(), "SUCCESS",
                    clientAddress);
        }
    }

    /**
     * The invitation the token opens, if it still can be used. Unknown, used, revoked and expired tokens all cost
     * one hash and one indexed lookup, and give the same empty answer.
     */
    @AcrossOwners
    @Transactional
    public Optional<Invitation> findUsable(String token) {
        String presented = hash(token == null ? "" : token);
        Instant now = clock.instant();
        return invitations.findByTokenHash(presented)
                .filter(found -> MessageDigest.isEqual(found.tokenHash().getBytes(StandardCharsets.US_ASCII),
                        presented.getBytes(StandardCharsets.US_ASCII)))
                .filter(found -> found.state(now) == Invitation.State.PENDING);
    }

    /**
     * Checks what the invited person chose and hashes the password. Nothing is stored. The password policy comes
     * before the availability of the user name, so that asking whether a name exists costs a valid password.
     *
     * @throws DomainException with a message for the person, never containing the password
     */
    @AcrossOwners
    public ChosenAccount choose(String username, String displayName, char[] password) {
        String name = username == null ? "" : username.strip();
        if (!USERNAME.matcher(name).matches()) {
            throw new RejectedFieldException("username",
                    "The user name must have 3 to 64 characters: letters, digits, dot, underscore"
                            + " or hyphen, starting with a letter or digit");
        }
        String shown = displayName == null || displayName.isBlank() ? null : displayName.strip();
        if (shown != null && shown.length() > MAX_DISPLAY_NAME) {
            throw new RejectedFieldException("displayName",
                    "The display name must have at most " + MAX_DISPLAY_NAME + " characters");
        }
        try {
            passwordPolicy.check(password, name);
        } catch (PasswordRejectedException rejected) {
            throw new RejectedFieldException("password", rejected.getMessage());
        }
        if (RESERVED_NAMES.contains(name.toLowerCase(Locale.ROOT)) || users.isUsernameTaken(name)) {
            throw new RejectedFieldException("username", "This user name is not available");
        }
        char[] copy = Arrays.copyOf(password, password.length);
        try {
            return new ChosenAccount(name, shown, hasher.hash(copy));
        } finally {
            Arrays.fill(copy, '\0');
        }
    }

    /**
     * Creates the account when the code from the new authenticator matches. Of two concurrent calls with the same
     * token one wins.
     *
     * @return the recovery codes, or empty when the code is wrong
     * @throws InvitationUnusableException when the invitation stopped being usable
     */
    @AcrossOwners
    @Transactional
    public Optional<List<String>> accept(String token, ChosenAccount chosen, byte[] totpSecret, String code,
            String clientAddress) {
        Invitation invitation = findUsable(token).orElseThrow(InvitationUnusableException::new);
        Instant now = clock.instant();
        OptionalLong step = TotpCodec.verify(totpSecret, code, now, null);
        if (step.isEmpty()) {
            return Optional.empty();
        }
        UUID userId = UUID.randomUUID();
        if (!invitations.claim(invitation.id(), userId, now)) {
            throw new InvitationUnusableException();
        }
        if (users.isUsernameTaken(chosen.username()) || users.findByEmail(invitation.email()).isPresent()) {
            throw new RejectedFieldException("username", "This user name is not available");
        }
        List<String> recoveryCodes = accounts.createEnrolledUser(userId, chosen.username(), chosen.passwordHash(),
                UserAccount.invited(chosen.displayName(), invitation.email(), invitation.roleCeiling()), totpSecret,
                step.getAsLong());
        audit.recordInCurrentTransactionFor(userId, chosen.username(), "web", "INVITATION_ACCEPTED",
                invitation.id().toString(), "SUCCESS", clientAddress);
        return Optional.of(recoveryCodes);
    }

    private String link(String token) {
        String base = publicUrl.publicBaseUrl().strip();
        String trimmed = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        return trimmed + ACCEPT_PATH + "?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
    }

    /**
     * What the invited person chose, kept in an encrypted cookie until the second factor is confirmed.
     */
    public record ChosenAccount(String username, String displayName, String passwordHash) {

        @Override
        public String toString() {
            return "ChosenAccount[username=" + username + ", passwordHash=***]";
        }
    }
}
