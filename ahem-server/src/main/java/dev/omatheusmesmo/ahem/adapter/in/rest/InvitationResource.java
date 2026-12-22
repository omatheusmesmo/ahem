package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.InvitationCreateRequest;
import dev.omatheusmesmo.ahem.api.InvitationCreatedResponse;
import dev.omatheusmesmo.ahem.api.InvitationResponse;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.security.CreatedInvitation;
import dev.omatheusmesmo.ahem.application.security.InvitationService;
import dev.omatheusmesmo.ahem.domain.Invitation;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/admin/invitations")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.INSTANCE_ADMIN)
public class InvitationResource {

    private final InvitationService invitations;
    private final StepUpGuard stepUp;
    private final CurrentActor currentActor;
    private final AuditActorResolver actorResolver;
    private final Clock clock;

    public InvitationResource(InvitationService invitations, StepUpGuard stepUp, CurrentActor currentActor,
            AuditActorResolver actorResolver, Clock clock) {
        this.invitations = invitations;
        this.stepUp = stepUp;
        this.currentActor = currentActor;
        this.actorResolver = actorResolver;
        this.clock = clock;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public RestResponse<InvitationCreatedResponse> create(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @Valid @NotNull InvitationCreateRequest request) {
        stepUp.requireRestStepUp(totpCode);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        CreatedInvitation created = invitations.create(request.email(), Role.fromRoleName(request.role()),
                currentActor.userId(), actor.actor(), actor.actorType(), actor.clientAddress());
        Invitation invitation = created.invitation();
        InvitationCreatedResponse body = new InvitationCreatedResponse(invitation.id(), invitation.email(),
                invitation.roleCeiling().roleName(), invitation.createdAt(), invitation.expiresAt(), created.link());
        return RestResponse.ResponseBuilder
                .<InvitationCreatedResponse> created(URI.create("/api/v1/admin/invitations/" + invitation.id()))
                .entity(body)
                .build();
    }

    @GET
    public List<InvitationResponse> list(
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        return invitations.list(new PageRequest(page, size)).stream().map(this::toResponse).toList();
    }

    @DELETE
    @Path("/{id}")
    public void revoke(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @PathParam("id") UUID id) {
        stepUp.requireRestStepUp(totpCode);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        invitations.revoke(id, actor.actor(), actor.actorType(), actor.clientAddress());
    }

    private InvitationResponse toResponse(Invitation invitation) {
        return new InvitationResponse(invitation.id(), invitation.email(), invitation.roleCeiling().roleName(),
                invitation.state(clock.instant()).name(), invitation.createdAt(), invitation.expiresAt(),
                invitation.acceptedAt(), invitation.revokedAt());
    }
}
