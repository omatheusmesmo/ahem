package io.github.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import io.github.omatheusmesmo.ahem.api.InfoResponse;
import io.github.omatheusmesmo.ahem.application.InfoService;
import io.github.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/info")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.READER)
public class InfoResource {

    private final InfoService service;

    public InfoResource(InfoService service) {
        this.service = service;
    }

    @GET
    public InfoResponse info() {
        return service.info();
    }
}
