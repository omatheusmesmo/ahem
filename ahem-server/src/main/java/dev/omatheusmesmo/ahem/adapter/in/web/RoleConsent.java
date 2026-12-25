package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthScopeRole;
import dev.omatheusmesmo.ahem.domain.Role;

/**
 * What the pages that grant a role to a client share: which roles this person may grant, what is preselected, and
 * the step-up that {@code approver} needs.
 */
@ApplicationScoped
class RoleConsent {

    private static final String APPROVER_NOTICE = "Approver is never preselected. If you want to grant it, select approver "
            + "and authorize again. Granting it may ask for an authenticator check first.";
    private static final String NO_WEB_SESSION_MESSAGE = "Granting approver access needs a signed-in web session. "
            + "Sign in to the web UI at /ui/login, then restart the sign-in flow from your client.";

    private final CurrentActor currentActor;
    private final StepUpGuard stepUp;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;

    RoleConsent(CurrentActor currentActor, StepUpGuard stepUp, AuditService audit, AuditActorResolver actorResolver) {
        this.currentActor = currentActor;
        this.stepUp = stepUp;
        this.audit = audit;
        this.actorResolver = actorResolver;
    }

    String noticeFor(String scope) {
        return OAuthScopeRole.requests(scope, Role.APPROVER) ? APPROVER_NOTICE : null;
    }

    List<RoleOption> options(Role requested) {
        Set<Role> mine = currentActor.roles();
        Role preselected = Stream.of(requested, Role.EDITOR, Role.READER)
                .filter(mine::contains)
                .findFirst()
                .orElse(Role.READER);
        return OAuthScopeRole.allowedRoles().stream()
                .filter(mine::contains)
                .map(role -> new RoleOption(role.roleName(), label(role), role == preselected))
                .toList();
    }

    Choice choose(String rawRole) {
        Optional<Role> chosen = OAuthScopeRole.parseChosenRole(rawRole);
        if (chosen.isEmpty()) {
            return Choice.refused("Select a valid role: reader, editor or approver.");
        }
        Role role = chosen.get();
        if (!currentActor.roles().contains(role)) {
            return Choice.refused("Your account cannot grant the " + role.roleName() + " role.");
        }
        if (role == Role.APPROVER) {
            if (stepUp.currentSession() == null) {
                return Choice.refused(NO_WEB_SESSION_MESSAGE);
            }
            if (!stepUp.isApproverGrantAllowed()) {
                return new Choice(role, null, true);
            }
        }
        return new Choice(role, null, false);
    }

    void recordApproverGrant(Role role, String clientId) {
        if (role == Role.APPROVER) {
            record("OAUTH_APPROVER_GRANTED", clientId);
        }
    }

    void record(String action, String clientId) {
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), action, clientId, "SUCCESS", actor.clientAddress());
    }

    private static String label(Role role) {
        return switch (role) {
            case READER -> "reader (read-only access)";
            case EDITOR -> "editor (draft and schedule; cannot approve or publish)";
            case APPROVER -> "approver (includes approval and publishing when enabled)";
            case ADMIN -> "admin";
        };
    }

    record Choice(Role role, String refusal, boolean needsStepUp) {

        static Choice refused(String refusal) {
            return new Choice(null, refusal, false);
        }
    }
}
