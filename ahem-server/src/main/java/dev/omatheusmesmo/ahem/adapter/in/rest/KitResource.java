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

import dev.omatheusmesmo.ahem.api.KitImportPathRequest;
import dev.omatheusmesmo.ahem.api.KitImportRequest;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.application.kits.KitImportService;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/kits")
@Produces(MediaType.APPLICATION_JSON)
public class KitResource {

    private final KitImportService kitImportService;

    public KitResource(KitImportService kitImportService) {
        this.kitImportService = kitImportService;
    }

    @POST
    @Path("/import")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<KitImportResponse> importKit(@Valid KitImportRequest request) {
        return RestResponse.ok(kitImportService.importDescriptor(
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
        boolean dryRun = request.effectiveDryRun() || dryRunQuery;
        return RestResponse.ok(kitImportService.importPath(request.path(), request.startDate(), dryRun, request.aiGenerated()));
    }
}
