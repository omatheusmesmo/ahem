package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.WebSessionResponse;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.WebSessionRepository;
import dev.omatheusmesmo.ahem.application.security.WebSessionService;
import dev.omatheusmesmo.ahem.domain.Roles;
import dev.omatheusmesmo.ahem.domain.WebSession;

@Path("/api/v1/admin/sessions")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.INSTANCE_ADMIN)
public class SessionAdminResource {

    private final WebSessionService sessions;
    private final StepUpGuard stepUp;
    private final AuditActorResolver actorResolver;

    public SessionAdminResource(WebSessionService sessions, StepUpGuard stepUp, AuditActorResolver actorResolver) {
        this.sessions = sessions;
        this.stepUp = stepUp;
        this.actorResolver = actorResolver;
    }

    @GET
    public List<WebSessionResponse> list(
            @QueryParam("userId") UUID userId,
            @QueryParam("page") @DefaultValue("0") @Min(0) @Max(100_000) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        return sessions.list(Optional.ofNullable(userId), new PageRequest(page, size)).stream()
                .map(SessionAdminResource::toResponse)
                .toList();
    }

    @DELETE
    @Path("/{id}")
    public void revoke(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @PathParam("id") UUID id) {
        stepUp.requireRestStepUp(totpCode);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        sessions.revokeAny(id, actor.actor(), actor.actorType(), actor.clientAddress());
    }

    private static WebSessionResponse toResponse(WebSessionRepository.Listed listed) {
        WebSession session = listed.session();
        return new WebSessionResponse(session.id(), session.userId(), listed.username(), session.createdAt(),
                session.lastSeenAt(), session.signInAddress(), session.lastSeenAddress(), session.userAgent());
    }
}
