package dev.omatheusmesmo.ahem.adapter.in.web;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.application.DuplicateResourceException;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.limits.Limits;
import dev.omatheusmesmo.ahem.application.limits.LimitsService;
import dev.omatheusmesmo.ahem.application.limits.Usage;
import dev.omatheusmesmo.ahem.application.security.CreatedInvitation;
import dev.omatheusmesmo.ahem.application.security.InvitationService;
import dev.omatheusmesmo.ahem.application.security.LastInstanceAdminException;
import dev.omatheusmesmo.ahem.application.security.LockdownActiveException;
import dev.omatheusmesmo.ahem.application.security.UserAdminService;
import dev.omatheusmesmo.ahem.application.security.UserDeletionRefusedException;
import dev.omatheusmesmo.ahem.application.security.UserDeletionService;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Invitation;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.vertx.ext.web.RoutingContext;

/**
 * Invite, list, disable and enable users. The only web page that names other users.
 */
@RolesAllowed(Roles.INSTANCE_ADMIN)
@Path("/ui/admin/users")
public class UiAdminUsersResource {

    private static final String PAGE = "/ui/admin/users";
    private static final int PAGE_SIZE = 50;
    private static final int MAX_EMAIL_LENGTH = 320;
    private static final String DISABLED_FLASH = "User disabled. Their sessions, API keys and OAuth grants are"
            + " revoked. Publications they approved stay approved: review the approved ones, using the audit log"
            + " entries PUBLICATION_APPROVED and PUBLICATION_BULK_APPROVED of this user.";

    private final Template usersTemplate;
    private final Template invitedTemplate;
    private final UserAdminService users;
    private final InvitationService invitations;
    private final StepUpGuard stepUp;
    private final CurrentActor currentActor;
    private final AuditActorResolver actorResolver;
    private final Clock clock;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;
    private final LimitsService limits;
    private final UserDeletionService deletions;

    @Inject
    UiAdminUsersResource(
            @Location("ui/admin-users.html") Template usersTemplate,
            @Location("ui/admin-invited.html") Template invitedTemplate,
            UserAdminService users,
            InvitationService invitations,
            StepUpGuard stepUp,
            CurrentActor currentActor,
            AuditActorResolver actorResolver,
            Clock clock,
            UiCsrf csrf,
            RoutingContext routingContext,
            LimitsService limits,
            UserDeletionService deletions) {
        this.deletions = deletions;
        this.limits = limits;
        this.usersTemplate = usersTemplate;
        this.invitedTemplate = invitedTemplate;
        this.users = users;
        this.invitations = invitations;
        this.stepUp = stepUp;
        this.currentActor = currentActor;
        this.actorResolver = actorResolver;
        this.clock = clock;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(
            @QueryParam("page") @DefaultValue("0") int page,
            @QueryParam("flash") String flash) {
        int safePage = Math.max(0, page);
        PageRequest request = new PageRequest(safePage, PAGE_SIZE);
        Instant now = clock.instant();
        List<UserView> rows = users.list(request).stream().map(this::toView).toList();
        List<InvitationView> pending = invitations.list(PageRequest.first(PAGE_SIZE)).stream()
                .map(invitation -> toView(invitation, now))
                .toList();
        TemplateInstance rendered = usersTemplate
                .data("active", "users")
                .data("flash", flash == null || flash.isBlank() ? null : flash)
                .data("users", rows)
                .data("invitations", pending)
                .data("page", safePage)
                .data("hasPrevious", safePage > 0)
                .data("previousPage", Math.max(0, safePage - 1))
                .data("hasNext", rows.size() == PAGE_SIZE)
                .data("nextPage", safePage + 1);
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @POST
    @Path("/invite")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public Response invite(
            @FormParam("email") String email,
            @FormParam("role") String role,
            @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(PAGE);
        }
        if (email == null || email.isBlank() || email.length() > MAX_EMAIL_LENGTH || !email.contains("@")
                || role == null || !List.of("reader", "editor", "approver").contains(role)) {
            return UiWebFlash.redirect(PAGE, "Enter an e-mail address and choose a role.");
        }
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        CreatedInvitation created;
        try {
            created = invitations.create(email, Role.fromRoleName(role), currentActor.userId(), actor.actor(),
                    actor.actorType(), actor.clientAddress());
        } catch (DuplicateResourceException | DomainException refused) {
            return UiWebFlash.redirect(PAGE, refused.getMessage());
        }
        TemplateInstance rendered = invitedTemplate
                .data("active", "users")
                .data("flash", null)
                .data("email", created.invitation().email())
                .data("expiresAt", created.invitation().expiresAt())
                .data("link", created.link());
        return Response.ok(UiTemplateSupport.withCsrf(rendered, routingContext, csrf)).build();
    }

    @POST
    @Path("/invitations/{id}/revoke")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response revoke(@PathParam("id") UUID id, @FormParam("csrf-token") String token) {
        return act(token, "Invitation revoked.", actor -> invitations.revoke(id, actor.actor(), actor.actorType(),
                actor.clientAddress()));
    }

    @POST
    @Path("/{id}/disable")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response disable(@PathParam("id") UUID id, @FormParam("csrf-token") String token) {
        return act(token, DISABLED_FLASH,
                actor -> users.disable(id, actor.actor(), actor.actorType(),
                        actor.clientAddress()));
    }

    @POST
    @Path("/{id}/enable")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response enable(@PathParam("id") UUID id, @FormParam("csrf-token") String token) {
        return act(token, "User enabled.", actor -> users.enable(id, actor.actor(), actor.actorType(),
                actor.clientAddress()));
    }

    @POST
    @Path("/{id}/delete")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response delete(@PathParam("id") UUID id, @FormParam("confirm") String confirm,
            @FormParam("csrf-token") String token) {
        if (csrf.valid(routingContext, token) && !"delete".equals(confirm)) {
            return UiWebFlash.redirect(PAGE, "Tick the box to confirm that everything of this user is deleted.");
        }
        return act(token, "Deletion started. The user disappears from this list when everything is removed.",
                actor -> {
                    users.requestDeletion(id, currentActor.userId(), actor.actor(), actor.actorType(),
                            actor.clientAddress());
                    deletions.resume(id);
                });
    }

    private Response act(String token, String done, Action action) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(PAGE);
        }
        try {
            action.run(actorResolver.current());
        } catch (ResourceNotFoundException | LastInstanceAdminException | UserDeletionRefusedException
                | LockdownActiveException refused) {
            return UiWebFlash.redirect(PAGE, refused.getMessage());
        }
        return UiWebFlash.redirect(PAGE, done);
    }

    private UserView toView(AppUser user) {
        Limits allowed = limits.limitsOf(user.id());
        Usage used = limits.usageOf(user.id());
        return new UserView(user.id(), user.username(), user.account().email(),
                user.account().instanceRole().name(), user.account().roleCeiling().name().toLowerCase(Locale.ROOT),
                user.isActive(), user.isInstanceAdmin(), user.isBeingDeleted(),
                mebibytes(used.mediaBytes()) + " of " + mebibytes(allowed.mediaBytes()) + " MiB",
                used.accounts() + " of " + allowed.accounts(),
                used.publicationsToday() + " of " + allowed.publicationsPerDay());
    }

    private static long mebibytes(long bytes) {
        return bytes / (1024 * 1024);
    }

    private static InvitationView toView(Invitation invitation, Instant now) {
        Invitation.State state = invitation.state(now);
        return new InvitationView(invitation.id(), invitation.email(), invitation.roleCeiling().roleName(),
                state.name(), invitation.expiresAt(), state == Invitation.State.PENDING);
    }

    private interface Action {
        void run(AuditActorResolver.ActorInfo actor);
    }

    @RegisterForReflection
    public record UserView(UUID id, String username, String email, String instanceRole, String roleCeiling,
            boolean active, boolean instanceAdmin, boolean deleting, String media, String accounts, String publicationsToday) {
    }

    @RegisterForReflection
    public record InvitationView(UUID id, String email, String role, String state, Instant expiresAt,
            boolean pending) {
    }
}
