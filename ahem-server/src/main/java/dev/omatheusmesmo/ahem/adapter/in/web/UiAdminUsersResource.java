package dev.omatheusmesmo.ahem.adapter.in.web;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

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
import dev.omatheusmesmo.ahem.application.limits.LimitOverrides;
import dev.omatheusmesmo.ahem.application.limits.Limits;
import dev.omatheusmesmo.ahem.application.limits.LimitsConfig;
import dev.omatheusmesmo.ahem.application.limits.LimitsService;
import dev.omatheusmesmo.ahem.application.limits.Usage;
import dev.omatheusmesmo.ahem.application.security.CreatedInvitation;
import dev.omatheusmesmo.ahem.application.security.InvitationService;
import dev.omatheusmesmo.ahem.application.security.LastInstanceAdminException;
import dev.omatheusmesmo.ahem.application.security.LockdownActiveException;
import dev.omatheusmesmo.ahem.application.security.UserAdminService;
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
    private static final long MEBIBYTE = 1024L * 1024;
    private static final Pattern WHOLE_NUMBER = Pattern.compile("\\d{1,12}");
    private static final List<String> CEILINGS = List.of("reader", "editor", "approver");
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
    private final LimitsConfig limitsConfig;
    private final Template userTemplate;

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
            LimitsConfig limitsConfig,
            @Location("ui/admin-user.html") Template userTemplate) {
        this.limitsConfig = limitsConfig;
        this.userTemplate = userTemplate;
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
                || role == null || !CEILINGS.contains(role)) {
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

    @GET
    @Path("/{id}")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance user(@PathParam("id") UUID id, @QueryParam("flash") String flash) {
        AppUser user = users.get(id);
        LimitOverrides set = limits.overridesOf(id);
        TemplateInstance rendered = userTemplate
                .data("active", "users")
                .data("flash", flash == null || flash.isBlank() ? null : flash)
                .data("user", toView(user))
                .data("mediaLimit", set.mediaBytes() == null ? "" : Long.toString(set.mediaBytes() / MEBIBYTE))
                .data("accountLimit", set.accounts() == null ? "" : set.accounts().toString())
                .data("publicationLimit",
                        set.publicationsPerDay() == null ? "" : set.publicationsPerDay().toString())
                .data("stepUpFresh", stepUp.isWebStepUpFresh())
                .data("stepUpUrl", UiSecurityResource.stepUpUrl(PAGE + "/" + id));
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @POST
    @Path("/{id}/limits")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response changeLimits(@PathParam("id") UUID id, @FormParam("mediaMebibytes") String media,
            @FormParam("accounts") String accounts, @FormParam("publicationsPerDay") String publications,
            @FormParam("csrf-token") String token) {
        return changeUser(id, token, actor -> {
            LimitOverrides overrides = new LimitOverrides(mediaBytes(media, limits.overridesOf(id).mediaBytes()),
                    count(accounts), count(publications));
            limits.change(id, overrides, actor.actor(), actor.actorType(), actor.clientAddress());
            return "Limits saved.";
        });
    }

    @POST
    @Path("/{id}/role")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response changeRole(@PathParam("id") UUID id, @FormParam("role") String role,
            @FormParam("csrf-token") String token) {
        return changeUser(id, token, actor -> {
            if (users.get(id).isInstanceAdmin() || role == null || !CEILINGS.contains(role)) {
                throw new DomainException("Choose a role for a user who is not the administrator.");
            }
            users.changeRoleCeiling(id, Role.fromRoleName(role), actor.actor(), actor.actorType(),
                    actor.clientAddress());
            return "Role saved.";
        });
    }

    private Response changeUser(UUID id, String token, Change change) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        String page = PAGE + "/" + id;
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(page);
        }
        users.get(id);
        try {
            return UiWebFlash.redirect(page, change.apply(actorResolver.current()));
        } catch (DomainException refused) {
            return UiWebFlash.redirect(page, refused.getMessage());
        }
    }

    /**
     * The form works in MiB. A value left as it was shown keeps the stored bytes, so saving another field does not
     * round it.
     */
    private Long mediaBytes(String text, Long stored) {
        String value = text == null ? "" : text.strip();
        if (value.isEmpty()) {
            return null;
        }
        long mebibytes = digits(value);
        if (stored != null && stored / MEBIBYTE == mebibytes) {
            return stored;
        }
        long max = limitsConfig.maxMediaBytes().asLongValue() / MEBIBYTE;
        if (mebibytes > max) {
            throw new DomainException("The media limit is at most " + max + " MiB on this instance");
        }
        return mebibytes * MEBIBYTE;
    }

    private static Integer count(String text) {
        String value = text == null ? "" : text.strip();
        if (value.isEmpty()) {
            return null;
        }
        long number = digits(value);
        if (number > Integer.MAX_VALUE) {
            throw new DomainException("That limit is too large");
        }
        return (int) number;
    }

    private static long digits(String value) {
        if (!WHOLE_NUMBER.matcher(value).matches()) {
            throw new DomainException("Limits are whole numbers, or blank for the default");
        }
        return Long.parseLong(value);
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
        } catch (ResourceNotFoundException | LastInstanceAdminException | LockdownActiveException refused) {
            return UiWebFlash.redirect(PAGE, refused.getMessage());
        }
        return UiWebFlash.redirect(PAGE, done);
    }

    private UserView toView(AppUser user) {
        Limits allowed = limits.limitsOf(user.id());
        Usage used = limits.usageOf(user.id());
        return new UserView(user.id(), user.username(), user.account().email(),
                user.account().instanceRole().name(), user.account().roleCeiling().name().toLowerCase(Locale.ROOT),
                user.isActive(), user.isInstanceAdmin(),
                mebibytes(used.mediaBytes()) + " of " + mebibytes(allowed.mediaBytes()) + " MiB",
                used.accounts() + " of " + allowed.accounts(),
                used.publicationsToday() + " of " + allowed.publicationsPerDay());
    }

    private static long mebibytes(long bytes) {
        return bytes / MEBIBYTE;
    }

    private static InvitationView toView(Invitation invitation, Instant now) {
        Invitation.State state = invitation.state(now);
        return new InvitationView(invitation.id(), invitation.email(), invitation.roleCeiling().roleName(),
                state.name(), invitation.expiresAt(), state == Invitation.State.PENDING);
    }

    private interface Change {
        String apply(AuditActorResolver.ActorInfo actor);
    }

    private interface Action {
        void run(AuditActorResolver.ActorInfo actor);
    }

    @RegisterForReflection
    public record UserView(UUID id, String username, String email, String instanceRole, String roleCeiling,
            boolean active, boolean instanceAdmin, String media, String accounts, String publicationsToday) {
    }

    @RegisterForReflection
    public record InvitationView(UUID id, String email, String role, String state, Instant expiresAt,
            boolean pending) {
    }
}
