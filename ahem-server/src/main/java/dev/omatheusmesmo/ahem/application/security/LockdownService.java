package dev.omatheusmesmo.ahem.application.security;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.ApiKeyRepository;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.DeviceAuthorizationRepository;
import dev.omatheusmesmo.ahem.application.port.InvitationRepository;
import dev.omatheusmesmo.ahem.application.port.LockdownRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthAuthorizationCodeRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthGrantRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthTokenRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.domain.Lockdown;

/**
 * Enters and lifts the instance lock down. Each change is one transaction: the switch, the revocations and the
 * audit event commit together or not at all.
 */
@ApplicationScoped
public class LockdownService {

    public static final String ENTERED = "LOCKDOWN_ENTERED";
    public static final String LIFTED = "LOCKDOWN_LIFTED";
    public static final String HELD_REASON = "Held by the lock down: its time passed while publishing was paused."
            + " Approve it again or set a new time.";
    public static final String INTERRUPTED_REASON = "Interrupted by the lock down while it was being published."
            + " Check on the network what already went out, then retry it.";
    private static final String TARGET = "instance";
    private static final String REVOCATION_REASON = "lockdown";

    private final LockdownRepository lockdowns;
    private final AppUserRepository users;
    private final OAuthGrantRepository grants;
    private final OAuthTokenRepository tokens;
    private final OAuthAuthorizationCodeRepository codes;
    private final DeviceAuthorizationRepository devices;
    private final ApiKeyRepository apiKeys;
    private final PublicationRepository publications;
    private final InvitationRepository invitations;
    private final AuditService audit;
    private final Clock clock;

    public LockdownService(LockdownRepository lockdowns, AppUserRepository users, OAuthGrantRepository grants,
            OAuthTokenRepository tokens, OAuthAuthorizationCodeRepository codes, DeviceAuthorizationRepository devices,
            ApiKeyRepository apiKeys,
            PublicationRepository publications, InvitationRepository invitations, AuditService audit, Clock clock) {
        this.lockdowns = lockdowns;
        this.users = users;
        this.grants = grants;
        this.tokens = tokens;
        this.codes = codes;
        this.devices = devices;
        this.apiKeys = apiKeys;
        this.publications = publications;
        this.invitations = invitations;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public Lockdown current() {
        return lockdowns.read();
    }

    /**
     * Refuses when a lock down is active, and keeps one from being entered until the caller's transaction ends.
     *
     * @throws LockdownActiveException while locked down
     */
    @Transactional
    public void requirePublishingAllowed() {
        if (lockdowns.readShared().active()) {
            throw new LockdownActiveException();
        }
    }

    /**
     * Whether a new authorization may be issued now. When it may, a lock down cannot be entered until the caller's
     * transaction ends, so what the caller issues is there to be revoked.
     */
    @Transactional
    public boolean tryAllowNewGrant() {
        return !lockdowns.readShared().active();
    }

    /**
     * Pauses publishing and revokes every web session, every OAuth grant, token, pending code and device sign-in and every
     * pending
     * invitation. Calling it during a lock down revokes again.
     *
     * @param revokeApiKeys revoke the API keys too, which cannot be undone
     * @param callingKeyId the API key making the request, which survives, or {@code null}
     */
    @Transactional
    public Lockdown enter(boolean revokeApiKeys, UUID callingKeyId, String actor, String actorType,
            String clientAddress) {
        Lockdown current = lockdowns.readForUpdate();
        Instant now = clock.instant();
        Lockdown entered = current.entered(now, actor);
        lockdowns.save(entered);
        users.incrementAllSessionVersions(now);
        grants.revokeAll(now, REVOCATION_REASON);
        tokens.revokeAll(now);
        codes.consumeAll(now);
        devices.denyAll();
        invitations.revokeAllPending(now);
        int keysRevoked = revokeApiKeys ? apiKeys.revokeAllExcept(callingKeyId, now) : 0;
        audit.recordInCurrentTransaction(actor, actorType, ENTERED,
                TARGET + (revokeApiKeys ? " (API keys revoked: " + keysRevoked + ")" : " (API keys kept)"),
                "SUCCESS", clientAddress);
        return entered;
    }

    /**
     * Lifts the lock down and takes back the approval of everything whose time has passed. Only the web UI calls
     * this, after a new sign-in with the second factor.
     *
     * @param sessionVersion the version of the calling session, so that a session revoked by a lock down entered
     *        while the request was running cannot lift it
     * @return how many publications need a new approval or a new time
     */
    @Transactional
    public int lift(UUID userId, int sessionVersion, String actor, String clientAddress) {
        Lockdown current = lockdowns.readForUpdate();
        boolean sessionRevoked = users.findById(userId)
                .map(user -> user.sessionVersion() != sessionVersion || !user.isActive())
                .orElse(true);
        if (sessionRevoked) {
            throw new StepUpRequiredException("Sign in again to lift the lock down");
        }
        Instant now = clock.instant();
        lockdowns.save(current.lifted(now, actor));
        int held = publications.holdDueAcrossOwners(now, HELD_REASON);
        audit.recordInCurrentTransaction(actor, "web", LIFTED, TARGET + " (publications held: " + held + ")",
                "SUCCESS", clientAddress);
        return held;
    }
}
