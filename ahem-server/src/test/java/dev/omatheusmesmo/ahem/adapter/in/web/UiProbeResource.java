package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.domain.Roles;

/**
 * Test-only web UI route that fails in a way nothing expects.
 */
@Path("/ui/probe")
public class UiProbeResource {

    static final String INTERNAL_DETAIL = "internal-detail-of-the-probe";

    @GET
    @Path("/unexpected")
    @Produces(MediaType.TEXT_HTML)
    @RolesAllowed(Roles.READER)
    public String unexpected() {
        throw new IllegalStateException(INTERNAL_DETAIL);
    }
}
