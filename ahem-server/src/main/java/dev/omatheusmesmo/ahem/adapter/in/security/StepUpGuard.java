package dev.omatheusmesmo.ahem.adapter.in.security;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import jakarta.enterprise.context.RequestScoped;

import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.StepUpRequiredException;
import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import dev.omatheusmesmo.ahem.domain.AppUser;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * Enforces fresh TOTP verification for sensitive operations on both the Web UI and REST API.
 */
@RequestScoped
public class StepUpGuard {

    public static final String TOTP_HEADER = "X-Ahem-Totp";

    private static final String PASSKEY_ONLY_REFUSAL = "Passkey only is on for this account, and a header cannot"
            + " carry a passkey. Do this in the web UI, or turn passkey only off under Security first.";

    private final SecurityIdentity identity;
    private final CurrentActor currentActor;
    private final AppUserService users;
    private final WebSecurityConfig config;
    private final AuditActorResolver actorResolver;
    private final Clock clock;

    public StepUpGuard(
            SecurityIdentity identity,
            CurrentActor currentActor,
            AppUserService users,
            WebSecurityConfig config,
            AuditActorResolver actorResolver,
            Clock clock) {
        this.identity = identity;
        this.currentActor = currentActor;
        this.users = users;
        this.config = config;
        this.actorResolver = actorResolver;
        this.clock = clock;
    }

    public int bulkApproveThreshold() {
        return config.stepUp().bulkApproveThreshold();
    }

    /**
     * Checks whether the current web session has a fresh TOTP verification. Returns true if TOTP is
     * not enrolled for the user or if {@code lastTotpVerifiedAt} is within {@code step-up.max-age}.
     */
    public boolean isWebStepUpFresh() {
        WebSessionInfo session = currentSession();
        if (session == null || !session.totpEnrolled()) {
            return true;
        }
        return isVerifiedWithinWindow(session.lastTotpVerifiedAt());
    }

    /**
     * Decides whether the current web session may grant the {@code approver} role through OAuth consent. Fails
     * closed without a web session. The TOTP state comes from the database, not from the session snapshot: an
     * account with TOTP enrolled needs a verification within {@code step-up.max-age}. An account without TOTP
     * needs no second factor, as with the other step-up checks.
     */
    public boolean isApproverGrantAllowed() {
        WebSessionInfo session = currentSession();
        if (session == null) {
            return false;
        }
        boolean totpEnrolled = users.findById(session.userId()).map(AppUser::totpEnabled).orElse(true);
        if (!totpEnrolled) {
            return true;
        }
        return isVerifiedWithinWindow(session.lastTotpVerifiedAt());
    }

    /**
     * Decides whether the current web session may lift a lock down: it was signed in after the lock down started,
     * the account has a second factor, and that factor was verified within {@code step-up.max-age}. Fails closed
     * without a web session. An account without a second factor has to enrol one first.
     */
    public LiftCheck lockdownLiftCheck(Instant enteredAt) {
        WebSessionInfo session = currentSession();
        if (session == null || session.createdAt().toEpochMilli() < enteredAt.toEpochMilli()) {
            return LiftCheck.SIGN_IN_AGAIN;
        }
        if (!users.findById(session.userId()).map(AppUser::totpEnabled).orElse(false)) {
            return LiftCheck.ENROL_SECOND_FACTOR;
        }
        Instant verifiedAt = session.lastTotpVerifiedAt();
        if (!isVerifiedWithinWindow(verifiedAt) || verifiedAt.toEpochMilli() < enteredAt.toEpochMilli()) {
            return LiftCheck.STEP_UP;
        }
        return LiftCheck.ALLOWED;
    }

    private boolean isVerifiedWithinWindow(Instant verifiedAt) {
        if (verifiedAt == null) {
            return false;
        }
        return !verifiedAt.plus(config.stepUp().maxAge()).isBefore(clock.instant());
    }

    public WebSessionInfo currentSession() {
        if (identity == null || identity.isAnonymous()) {
            return null;
        }
        return identity.getAttribute(WebSessionIdentityProvider.SESSION_INFO_ATTRIBUTE);
    }

    private String credentialOf(AuditActorResolver.ActorInfo actor) {
        if (identity != null && !identity.isAnonymous()) {
            Object apiKeyId = identity.getAttribute(ApiKeyIdentityProvider.API_KEY_ID);
            if (apiKeyId != null) {
                return "api-key:" + apiKeyId;
            }
            Object grantId = identity.getAttribute(OAuthTokenIdentityProvider.OAUTH_GRANT_ID);
            if (grantId != null) {
                return "oauth-grant:" + grantId;
            }
        }
        return actor.actorType() + ":" + actor.actor();
    }

    /**
     * Enforces step-up on REST endpoints when the owner of the credential has TOTP enrolled. Callers must provide
     * a valid 6-digit TOTP code of that owner in the {@code X-Ahem-Totp} header. With passkey only on, no code is
     * accepted and the request is refused.
     */
    public void requireRestStepUp(String totpHeader) {
        Optional<AppUser> owner = users.findById(currentActor.userId());
        if (owner.isEmpty() || !owner.get().totpEnabled()) {
            return;
        }
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        boolean passkeyOnly = users.isPasskeyOnly(owner.get().id());
        if (totpHeader == null || totpHeader.isBlank()) {
            throw new StepUpRequiredException(passkeyOnly ? PASSKEY_ONLY_REFUSAL
                    : "Step-up authentication required: provide a valid TOTP code in the " + TOTP_HEADER + " header.");
        }
        boolean verified = users.verifyRestStepUpCode(owner.get().id(), totpHeader, credentialOf(actor),
                actor.actor(), actor.actorType(), actor.clientAddress());
        if (!verified) {
            throw new StepUpRequiredException(passkeyOnly ? PASSKEY_ONLY_REFUSAL
                    : "Step-up authentication failed: the TOTP code in " + TOTP_HEADER + " was not accepted.");
        }
    }

    public enum LiftCheck {
        ALLOWED,
        SIGN_IN_AGAIN,
        ENROL_SECOND_FACTOR,
        STEP_UP
    }
}
