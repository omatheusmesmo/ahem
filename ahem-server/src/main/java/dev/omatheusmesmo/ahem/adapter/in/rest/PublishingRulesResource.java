package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.api.PublishingRulesResponse;
import dev.omatheusmesmo.ahem.application.content.PublishingRulesService;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/rules")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.READER)
public class PublishingRulesResource {

    private final PublishingRulesService service;

    public PublishingRulesResource(PublishingRulesService service) {
        this.service = service;
    }

    @GET
    public PublishingRulesResponse rules() {
        return service.rules();
    }
}
