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
import jakarta.ws.rs.DELETE;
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

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.RoleCeilingRequest;
import dev.omatheusmesmo.ahem.api.UserLimitsRequest;
import dev.omatheusmesmo.ahem.api.UserResponse;
import dev.omatheusmesmo.ahem.api.UserUsageResponse;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.limits.LimitOverrides;
import dev.omatheusmesmo.ahem.application.limits.Limits;
import dev.omatheusmesmo.ahem.application.limits.LimitsService;
import dev.omatheusmesmo.ahem.application.limits.Usage;
import dev.omatheusmesmo.ahem.application.security.UserAdminService;
import dev.omatheusmesmo.ahem.application.security.UserDeletionService;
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
    private final LimitsService limits;
    private final UserDeletionService deletions;
    private final CurrentActor currentActor;

    public UserAdminResource(UserAdminService users, StepUpGuard stepUp, AuditActorResolver actorResolver,
            LimitsService limits, UserDeletionService deletions, CurrentActor currentActor) {
        this.deletions = deletions;
        this.currentActor = currentActor;
        this.limits = limits;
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

    /**
     * Deletes a user and what they own. Answers 204 when done, and 202 when something (a publication being sent,
     * the vault) keeps it from finishing now: it is retried, and asking again retries at once.
     */
    @DELETE
    @Path("/{id}")
    public RestResponse<Void> delete(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @PathParam("id") UUID id) {
        stepUp.requireRestStepUp(totpCode);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        users.requestDeletion(id, currentActor.userId(), actor.actor(), actor.actorType(), actor.clientAddress());
        return deletions.resume(id) ? RestResponse.noContent() : RestResponse.accepted();
    }

    @GET
    @Path("/usage")
    public List<UserUsageResponse> usage(
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        return users.list(new PageRequest(page, size)).stream().map(user -> usageOf(user.id())).toList();
    }

    @GET
    @Path("/{id}/usage")
    public UserUsageResponse usage(@PathParam("id") UUID id) {
        return usageOf(users.get(id).id());
    }

    @PUT
    @Path("/{id}/limits")
    @Consumes(MediaType.APPLICATION_JSON)
    public UserUsageResponse changeLimits(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @PathParam("id") UUID id,
            @Valid @NotNull UserLimitsRequest request) {
        stepUp.requireRestStepUp(totpCode);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        UUID userId = users.get(id).id();
        limits.change(userId,
                new LimitOverrides(request.mediaBytes(), request.accounts(), request.publicationsPerDay()),
                actor.actor(), actor.actorType(), actor.clientAddress());
        return usageOf(userId);
    }

    private UserUsageResponse usageOf(UUID userId) {
        Limits allowed = limits.limitsOf(userId);
        Usage used = limits.usageOf(userId);
        return new UserUsageResponse(userId, used.mediaBytes(), allowed.mediaBytes(), used.accounts(),
                allowed.accounts(), used.publicationsToday(), allowed.publicationsPerDay());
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
