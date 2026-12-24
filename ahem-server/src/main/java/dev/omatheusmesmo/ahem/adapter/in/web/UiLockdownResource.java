package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.util.Optional;

import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard.LiftCheck;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionInfo;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.security.ApiKeyService;
import dev.omatheusmesmo.ahem.application.security.CreatedApiKey;
import dev.omatheusmesmo.ahem.application.security.LockdownService;
import dev.omatheusmesmo.ahem.domain.Lockdown;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.INSTANCE_ADMIN)
@RequestScoped
@Path("/ui/security/lockdown")
public class UiLockdownResource {

    private static final String PAGE = "/ui/security/lockdown";
    private static final String RECOVERY_KEY_NAME = "recovery-after-lockdown";

    private final Template lockdownTemplate;
    private final Template liftedTemplate;
    private final LockdownService lockdown;
    private final ApiKeyService apiKeys;
    private final AuditService audit;
    private final StepUpGuard stepUp;
    private final AuditActorResolver actorResolver;
    private final WebSessionCodec codec;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    @Inject
    UiLockdownResource(
            @Location("ui/lockdown.html") Template lockdownTemplate,
            @Location("ui/lockdown-lifted.html") Template liftedTemplate,
            LockdownService lockdown,
            ApiKeyService apiKeys,
            AuditService audit,
            StepUpGuard stepUp,
            AuditActorResolver actorResolver,
            WebSessionCodec codec,
            UiCsrf csrf,
            RoutingContext routingContext) {
        this.lockdownTemplate = lockdownTemplate;
        this.liftedTemplate = liftedTemplate;
        this.lockdown = lockdown;
        this.apiKeys = apiKeys;
        this.audit = audit;
        this.stepUp = stepUp;
        this.actorResolver = actorResolver;
        this.codec = codec;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(@QueryParam("flash") String flash) {
        Lockdown state = lockdown.current();
        TemplateInstance rendered = lockdownTemplate
                .data("active", "security")
                .data("flash", UiNotice.text(flash))
                .data("lockedDown", state.active())
                .data("since", state.active() ? state.enteredAt().toString() : "")
                .data("by", state.active() ? state.enteredBy() : "")
                .data("check", state.active() ? stepUp.lockdownLiftCheck(state.enteredAt()).name() : "");
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @POST
    @Path("/enter")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response enter(
            @FormParam("revokeApiKeys") String revokeApiKeys,
            @FormParam("csrf-token") String csrfToken) {
        csrf.require(routingContext, csrfToken);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        lockdown.enter("true".equals(revokeApiKeys), null, actor.actor(), actor.actorType(), actor.clientAddress());
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        return Response.seeOther(URI.create("/ui/login?lockdown=1"))
                .cookie(codec.clearSessionCookie(secure), codec.clearChallengeCookie(secure))
                .build();
    }

    @POST
    @Path("/leave")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public Response leave(@FormParam("csrf-token") String csrfToken) {
        csrf.require(routingContext, csrfToken);
        Lockdown state = lockdown.current();
        if (!state.active()) {
            throw ProblemType.ILLEGAL_STATUS_TRANSITION.problem().withDetail("There is no lock down to lift.").build();
        }
        LiftCheck check = stepUp.lockdownLiftCheck(state.enteredAt());
        switch (check) {
            case SIGN_IN_AGAIN -> {
                return Response.seeOther(URI.create("/ui/login?lockdown=1")).build();
            }
            case ENROL_SECOND_FACTOR -> {
                throw ProblemType.SECOND_FACTOR_REQUIRED.problem().withDetail("Enrol an authenticator app first.")
                        .build();
            }
            case STEP_UP -> {
                return UiSecurityResource.redirectToStepUp(PAGE);
            }
            case ALLOWED -> {
            }
        }
        WebSessionInfo session = stepUp.currentSession();
        if (session == null) {
            return Response.seeOther(URI.create("/ui/login?lockdown=1")).build();
        }
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        int held = lockdown.lift(session.userId(), session.sessionVersion(), actor.actor(), actor.clientAddress());
        Optional<CreatedApiKey> recovery = apiKeys.createIfNoActiveAdmin(session.userId(), RECOVERY_KEY_NAME);
        recovery.ifPresent(created -> audit.record(actor.actor(), actor.actorType(), "API_KEY_CREATED",
                created.apiKey().id().toString(), "SUCCESS", actor.clientAddress()));
        TemplateInstance rendered = liftedTemplate
                .data("active", "security")
                .data("flash", null)
                .data("held", held)
                .data("newKey", recovery.map(CreatedApiKey::secret).orElse(null));
        return Response.ok(UiTemplateSupport.withCsrf(rendered, routingContext, csrf)).build();
    }
}
