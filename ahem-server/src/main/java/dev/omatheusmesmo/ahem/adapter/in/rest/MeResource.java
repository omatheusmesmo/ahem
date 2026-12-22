package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.MeResponse;
import dev.omatheusmesmo.ahem.api.PasswordChangeRequest;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.UserAdminService;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;

/**
 * The caller's own account. It never names another user.
 */
@Path("/api/v1/me")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.READER)
public class MeResource {

    private final CurrentActor currentActor;
    private final UserAdminService users;
    private final AppUserService accounts;
    private final StepUpGuard stepUp;
    private final AuditActorResolver actorResolver;

    public MeResource(CurrentActor currentActor, UserAdminService users, AppUserService accounts, StepUpGuard stepUp,
            AuditActorResolver actorResolver) {
        this.currentActor = currentActor;
        this.users = users;
        this.accounts = accounts;
        this.stepUp = stepUp;
        this.actorResolver = actorResolver;
    }

    @GET
    public MeResponse me() {
        AppUser user = users.get(currentActor.userId());
        Set<String> roles = currentActor.roles().stream().map(Role::roleName)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (currentActor.isInstanceAdmin()) {
            roles.add(Roles.INSTANCE_ADMIN);
        }
        return new MeResponse(user.id(), user.username(), user.account().displayName(), user.account().email(),
                user.account().instanceRole().name(), user.account().roleCeiling().name().toLowerCase(Locale.ROOT),
                roles);
    }

    @PUT
    @Path("/password")
    @Consumes(MediaType.APPLICATION_JSON)
    public void changePassword(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @Valid @NotNull PasswordChangeRequest request) {
        stepUp.requireRestStepUp(totpCode);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        char[] current = request.currentPassword().toCharArray();
        char[] replacement = request.newPassword().toCharArray();
        try {
            accounts.changePassword(currentActor.userId(), current, replacement, actor.actor(), actor.actorType(),
                    actor.clientAddress());
        } finally {
            Arrays.fill(current, '\0');
            Arrays.fill(replacement, '\0');
        }
    }
}
