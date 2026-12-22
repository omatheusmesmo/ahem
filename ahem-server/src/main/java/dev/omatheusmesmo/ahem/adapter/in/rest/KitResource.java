package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.io.IOException;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.KitImportPathRequest;
import dev.omatheusmesmo.ahem.api.KitImportRequest;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.application.kits.KitImportService;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.security.ForbiddenException;

@Path("/api/v1/kits")
@Produces(MediaType.APPLICATION_JSON)
public class KitResource {

    private final KitImportService kitImportService;

    private final CurrentActor currentActor;

    public KitResource(KitImportService kitImportService, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.kitImportService = kitImportService;
    }

    @POST
    @Path("/import")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<KitImportResponse> importKit(@Valid KitImportRequest request) {
        return RestResponse.ok(kitImportService.importDescriptor(currentActor.userId(),
                request.descriptor(),
                request.startDate(),
                request.effectiveDryRun(),
                request.aiGenerated(),
                null));
    }

    @POST
    @Path("/import-path")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<KitImportResponse> importPath(
            @Valid KitImportPathRequest request,
            @QueryParam("dryRun") @DefaultValue("false") boolean dryRunQuery) throws IOException {
        if (!currentActor.ownerIsInstanceAdmin()) {
            throw new ForbiddenException(
                    "Path import reads the server kit directory and is for the instance administrator. Upload the media"
                            + " and use POST /api/v1/kits/import instead");
        }
        boolean dryRun = request.effectiveDryRun() || dryRunQuery;
        return RestResponse.ok(kitImportService.importPath(currentActor.userId(), request.path(), request.startDate(), dryRun,
                request.aiGenerated()));
    }
}
