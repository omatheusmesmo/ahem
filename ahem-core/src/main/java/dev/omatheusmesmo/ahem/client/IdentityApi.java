package dev.omatheusmesmo.ahem.client;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.api.MeResponse;

/**
 * Who a credential belongs to, as every REST client of the server asks. The client interface that extends this one
 * declares the base path. The method names the media type it accepts, because the Quarkus REST client does not apply
 * the {@code @Produces} of the extending interface to inherited methods.
 */
public interface IdentityApi {

    @GET
    @Path("/me")
    @Produces(MediaType.APPLICATION_JSON)
    MeResponse me(@HeaderParam("Authorization") String authorization);
}
