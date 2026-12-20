package dev.omatheusmesmo.ahem.cli;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import dev.omatheusmesmo.ahem.api.InfoResponse;

@RegisterRestClient(configKey = "ahem-api")
@Path("/api/v1")
@Produces(MediaType.APPLICATION_JSON)
public interface AhemApi {

    @GET
    @Path("/info")
    InfoResponse info(@HeaderParam("Authorization") String authorization);
}
