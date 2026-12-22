package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.RoleCeilingRequest;
import dev.omatheusmesmo.ahem.api.UserResponse;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.security.UserAdminService;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/admin/users")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.INSTANCE_ADMIN)
public class UserAdminResource {

    private final UserAdminService users;
    private final StepUpGuard stepUp;
    private final AuditActorResolver actorResolver;

    public UserAdminResource(UserAdminService users, StepUpGuard stepUp, AuditActorResolver actorResolver) {
        this.users = users;
        this.stepUp = stepUp;
        this.actorResolver = actorResolver;
    }

    @GET
    public List<UserResponse> list(
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        return users.list(new PageRequest(page, size)).stream().map(UserAdminResource::toResponse).toList();
    }

    @GET
    @Path("/{id}")
    public UserResponse get(@PathParam("id") UUID id) {
        return toResponse(users.get(id));
    }

    @PUT
    @Path("/{id}/role-ceiling")
    @Consumes(MediaType.APPLICATION_JSON)
    public UserResponse changeRoleCeiling(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @PathParam("id") UUID id,
            @Valid @NotNull RoleCeilingRequest request) {
        stepUp.requireRestStepUp(totpCode);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        return toResponse(users.changeRoleCeiling(id, Role.fromRoleName(request.role()), actor.actor(),
                actor.actorType(), actor.clientAddress()));
    }

    @POST
    @Path("/{id}/disable")
    public UserResponse disable(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @PathParam("id") UUID id) {
        stepUp.requireRestStepUp(totpCode);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        return toResponse(users.disable(id, actor.actor(), actor.actorType(), actor.clientAddress()));
    }

    @POST
    @Path("/{id}/enable")
    public UserResponse enable(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @PathParam("id") UUID id) {
        stepUp.requireRestStepUp(totpCode);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        return toResponse(users.enable(id, actor.actor(), actor.actorType(), actor.clientAddress()));
    }

    private static UserResponse toResponse(AppUser user) {
        return new UserResponse(user.id(), user.username(), user.account().displayName(), user.account().email(),
                user.account().instanceRole().name(), user.account().roleCeiling().name().toLowerCase(Locale.ROOT),
                user.account().status().name(), user.createdAt(), user.account().disabledAt());
    }
}
