package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.ApiKeyIdentityProvider;
import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.LockdownRequest;
import dev.omatheusmesmo.ahem.api.LockdownResponse;
import dev.omatheusmesmo.ahem.application.security.LockdownService;
import dev.omatheusmesmo.ahem.domain.Lockdown;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.security.ForbiddenException;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * Reads and enters the lock down. Nothing here lifts it: that takes the web UI and a second factor.
 */
@Path("/api/v1/admin/lockdown")
@Produces(MediaType.APPLICATION_JSON)
public class LockdownResource {

    private final LockdownService lockdown;
    private final AuditActorResolver actorResolver;
    private final SecurityIdentity identity;
    private final CurrentActor currentActor;

    public LockdownResource(LockdownService lockdown, AuditActorResolver actorResolver, SecurityIdentity identity,
            CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.lockdown = lockdown;
        this.actorResolver = actorResolver;
        this.identity = identity;
    }

    @GET
    @RolesAllowed(Roles.READER)
    public LockdownResponse status() {
        if (!currentActor.ownerIsInstanceAdmin()) {
            throw new ForbiddenException();
        }
        return toResponse(lockdown.current());
    }

    @POST
    @RolesAllowed(Roles.INSTANCE_ADMIN)
    @Consumes(MediaType.APPLICATION_JSON)
    public LockdownResponse enter(@Valid @NotNull LockdownRequest request) {
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        UUID callingKey = identity.getAttribute(ApiKeyIdentityProvider.API_KEY_ID);
        return toResponse(lockdown.enter(request.revokeApiKeys(), callingKey, actor.actor(), actor.actorType(),
                actor.clientAddress()));
    }

    private static LockdownResponse toResponse(Lockdown state) {
        return new LockdownResponse(state.active(), state.enteredAt(), state.enteredBy(), state.liftedAt());
    }
}
