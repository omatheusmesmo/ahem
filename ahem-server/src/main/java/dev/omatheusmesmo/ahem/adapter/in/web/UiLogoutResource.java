package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;

import jakarta.enterprise.context.RequestScoped;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionInfo;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.security.WebSessionService;
import io.vertx.ext.web.RoutingContext;

@RequestScoped
@Path("/ui/logout")
public class UiLogoutResource {

    private final RoutingContext routingContext;
    private final UiCsrf csrf;
    private final WebSessionCodec codec;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;
    private final StepUpGuard stepUp;
    private final WebSessionService sessions;

    UiLogoutResource(
            RoutingContext routingContext,
            UiCsrf csrf,
            WebSessionCodec codec,
            AuditService audit,
            AuditActorResolver actorResolver,
            StepUpGuard stepUp,
            WebSessionService sessions) {
        this.routingContext = routingContext;
        this.csrf = csrf;
        this.codec = codec;
        this.audit = audit;
        this.actorResolver = actorResolver;
        this.stepUp = stepUp;
        this.sessions = sessions;
    }

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response logout(@FormParam("csrf-token") String csrfToken) {
        if (!csrf.valid(routingContext, csrfToken)) {
            return Response.seeOther(URI.create("/ui/error?message=Invalid%20request")).build();
        }
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "LOGOUT", actor.actor(), "SUCCESS", actor.clientAddress());
        WebSessionInfo session = stepUp.currentSession();
        if (session != null) {
            sessions.signOut(session.sessionId());
        }
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        return Response.seeOther(URI.create("/ui/login"))
                .cookie(codec.clearSessionCookie(secure), codec.clearChallengeCookie(secure))
                .build();
    }
}
