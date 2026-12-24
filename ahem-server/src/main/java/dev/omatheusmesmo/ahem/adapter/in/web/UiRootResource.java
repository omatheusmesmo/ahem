package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;

import jakarta.annotation.security.PermitAll;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

/**
 * The bare address of the instance. It holds nothing of its own: a browser that opens it is sent to the web UI, which
 * asks an anonymous visitor to sign in.
 */
@PermitAll
@Path("/")
public class UiRootResource {

    @GET
    public Response root() {
        return Response.seeOther(URI.create(UiRedirectTargets.DEFAULT_TARGET)).build();
    }
}
