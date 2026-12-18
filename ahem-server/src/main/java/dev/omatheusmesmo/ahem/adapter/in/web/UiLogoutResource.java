package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;

import jakarta.enterprise.context.RequestScoped;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import io.vertx.ext.web.RoutingContext;

@RequestScoped
@Path("/ui/logout")
public class UiLogoutResource {

    private final RoutingContext routingContext;
    private final UiCsrf csrf;

    UiLogoutResource(RoutingContext routingContext, UiCsrf csrf) {
        this.routingContext = routingContext;
        this.csrf = csrf;
    }

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response logout(@FormParam("csrf-token") String csrfToken) {
        if (!csrf.valid(routingContext, csrfToken)) {
            return Response.seeOther(URI.create("/ui/error?message=Invalid%20request")).build();
        }
        if (routingContext.session() != null) {
            routingContext.session().destroy();
        }
        return Response.seeOther(URI.create("/ui/login")).build();
    }
}
