package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.UserSettingsRequest;
import dev.omatheusmesmo.ahem.api.UserSettingsResponse;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.settings.UserSettingsService;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/me/settings")
@Produces(MediaType.APPLICATION_JSON)
public class UserSettingsResource {

    private final UserSettingsService settings;
    private final CurrentActor currentActor;
    private final StepUpGuard stepUp;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;

    public UserSettingsResource(UserSettingsService settings, CurrentActor currentActor, StepUpGuard stepUp,
            AuditService audit, AuditActorResolver actorResolver) {
        this.settings = settings;
        this.currentActor = currentActor;
        this.stepUp = stepUp;
        this.audit = audit;
        this.actorResolver = actorResolver;
    }

    @GET
    @RolesAllowed(Roles.READER)
    public UserSettingsResponse get() {
        return toResponse(settings.get(currentActor.userId()));
    }

    @PUT
    @RolesAllowed(Roles.APPROVER)
    public UserSettingsResponse save(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @NotNull @Valid UserSettingsRequest request) {
        stepUp.requireRestStepUp(totpCode);
        UserSettingsService.Settings saved = settings.save(currentActor.userId(), request.xMonthlyBudgetUsd(),
                request.webhookUrl(), request.webhookSecret());
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "USER_SETTINGS_CHANGED", currentActor.userId().toString(),
                "SUCCESS", actor.clientAddress());
        return toResponse(saved);
    }

    private static UserSettingsResponse toResponse(UserSettingsService.Settings stored) {
        return new UserSettingsResponse(stored.xMonthlyBudgetUsd(), stored.webhookConfigured());
    }
}
