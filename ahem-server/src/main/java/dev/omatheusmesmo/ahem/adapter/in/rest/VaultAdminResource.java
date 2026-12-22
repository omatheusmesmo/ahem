package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.VaultMigrationResponse;
import dev.omatheusmesmo.ahem.api.VaultRotationResponse;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkAppService;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.settings.UserSettingsService;
import dev.omatheusmesmo.ahem.application.vault.VaultMigration;
import dev.omatheusmesmo.ahem.application.vault.VaultMigrationService;
import dev.omatheusmesmo.ahem.application.vault.VaultRotation;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/admin/vault")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.INSTANCE_ADMIN)
public class VaultAdminResource {

    private final CredentialVault vault;
    private final VaultMigrationService migration;
    private final AppUserService users;
    private final StepUpGuard stepUp;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;

    private final NetworkAppService apps;
    private final UserSettingsService userSettings;

    public VaultAdminResource(
            CredentialVault vault,
            NetworkAppService apps,
            UserSettingsService userSettings,
            VaultMigrationService migration,
            AppUserService users,
            StepUpGuard stepUp,
            AuditService audit,
            AuditActorResolver actorResolver) {
        this.vault = vault;
        this.apps = apps;
        this.userSettings = userSettings;
        this.migration = migration;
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
        int totpRotated = users.reencryptTotpSecrets() + apps.reencrypt(null)
                + userSettings.reencrypt(null);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "VAULT_ROTATED",
                "v" + rotation.activeKeyVersion() + " (" + (rotation.reencrypted() + totpRotated) + ")", "SUCCESS",
                actor.clientAddress());
        return new VaultRotationResponse(rotation.activeKeyVersion(), rotation.reencrypted() + totpRotated);
    }

    /**
     * Resumably and idempotently migrates stored credentials and TOTP secrets to the active vault
     * key provider. Pass {@code sourceProvider} to restrict migration to rows sealed by a specific
     * provider; omit it to migrate every row not yet on the active provider and key version.
     */
    @POST
    @Path("/migrate")
    public VaultMigrationResponse migrate(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @QueryParam("sourceProvider") String sourceProvider) {
        stepUp.requireRestStepUp(totpCode);
        VaultMigration result = migration.migrate(sourceProvider);
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "VAULT_MIGRATED",
                result.targetProvider() + " v" + result.targetKeyVersion() + " (credentials="
                        + result.credentialsMigrated() + ", totp=" + result.totpSecretsMigrated() + ")",
                "SUCCESS", actor.clientAddress());
        return new VaultMigrationResponse(
                result.targetProvider(),
                result.targetKeyVersion(),
                result.credentialsMigrated(),
                result.totpSecretsMigrated(),
                result.remaining());
    }
}
