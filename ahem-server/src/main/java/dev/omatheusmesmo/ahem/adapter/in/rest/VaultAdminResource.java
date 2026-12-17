package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.api.VaultRotationResponse;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.vault.VaultRotation;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/admin/vault")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.ADMIN)
public class VaultAdminResource {

    private final CredentialVault vault;

    public VaultAdminResource(CredentialVault vault) {
        this.vault = vault;
    }

    /**
     * Moves every stored credential to the active vault key. Calling it again changes nothing.
     */
    @POST
    @Path("/rotate")
    public VaultRotationResponse rotate() {
        VaultRotation rotation = vault.rotate();
        return new VaultRotationResponse(rotation.activeKeyVersion(), rotation.reencrypted());
    }
}
