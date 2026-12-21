package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.VaultRotationResponse;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.vault.VaultRotation;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/admin/vault")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.ADMIN)
public class VaultAdminResource {

    private final CredentialVault vault;
    private final AppUserService users;
    private final StepUpGuard stepUp;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;

    public VaultAdminResource(
            CredentialVault vault,
            AppUserService users,
            StepUpGuard stepUp,
            AuditService audit,
            AuditActorResolver actorResolver) {
        this.vault = vault;
        this.users = users;
        this.stepUp = stepUp;
        this.audit = audit;
        this.actorResolver = actorResolver;
    }

    /**
     * Moves every stored credential and TOTP secret to the active vault key. Calling it again
     * changes nothing.
     */
    @POST
    @Path("/rotate")
    public VaultRotationResponse rotate(@HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode) {
        stepUp.requireRestStepUp(totpCode);
        VaultRotation rotation = vault.rotate();
        int totpRotated = users.reencryptTotpSecrets();
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "VAULT_ROTATED",
                "v" + rotation.activeKeyVersion() + " (" + (rotation.reencrypted() + totpRotated) + ")", "SUCCESS",
                actor.clientAddress());
        return new VaultRotationResponse(rotation.activeKeyVersion(), rotation.reencrypted() + totpRotated);
    }
}
