package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.NetworkAppRequest;
import dev.omatheusmesmo.ahem.api.NetworkAppResponse;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkAppService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.NetworkApp;
import dev.omatheusmesmo.ahem.domain.Roles;
import dev.omatheusmesmo.ahem.domain.Secret;

@Path("/api/v1/me/network-apps")
@Produces(MediaType.APPLICATION_JSON)
public class NetworkAppResource {

    private final NetworkAppService apps;
    private final CurrentActor currentActor;
    private final StepUpGuard stepUp;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;

    public NetworkAppResource(NetworkAppService apps, CurrentActor currentActor, StepUpGuard stepUp,
            AuditService audit, AuditActorResolver actorResolver) {
        this.apps = apps;
        this.currentActor = currentActor;
        this.stepUp = stepUp;
        this.audit = audit;
        this.actorResolver = actorResolver;
    }

    @GET
    @RolesAllowed(Roles.READER)
    public List<NetworkAppResponse> list() {
        return apps.list(currentActor.userId()).stream()
                .map(NetworkAppResource::toResponse)
                .toList();
    }

    @PUT
    @Path("/{network}")
    @RolesAllowed(Roles.APPROVER)
    public NetworkAppResponse save(
            @PathParam("network") String rawNetwork,
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @NotNull @Valid NetworkAppRequest request) {
        Network network = NetworkPathParser.parse(rawNetwork);
        stepUp.requireRestStepUp(totpCode);
        NetworkApp saved = apps.save(currentActor.userId(), network, request.clientId(),
                Secret.of(request.clientSecret()), request.configurationId());
        record("NETWORK_APP_SAVED", network);
        return toResponse(saved);
    }

    @DELETE
    @Path("/{network}")
    @RolesAllowed(Roles.APPROVER)
    public void delete(
            @PathParam("network") String rawNetwork,
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode) {
        Network network = NetworkPathParser.parse(rawNetwork);
        stepUp.requireRestStepUp(totpCode);
        if (!apps.delete(currentActor.userId(), network)) {
            throw new NotFoundException("There is no developer app for " + NetworkClientSettings.slug(network));
        }
        record("NETWORK_APP_DELETED", network);
    }

    private void record(String action, Network network) {
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), action, NetworkClientSettings.slug(network), "SUCCESS",
                actor.clientAddress());
    }

    private static NetworkAppResponse toResponse(NetworkApp app) {
        return new NetworkAppResponse(NetworkClientSettings.slug(app.network()), app.clientId(),
                app.configurationId(), app.createdAt(), app.updatedAt());
    }
}
