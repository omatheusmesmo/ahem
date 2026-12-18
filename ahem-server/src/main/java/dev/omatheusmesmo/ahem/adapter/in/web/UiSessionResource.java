package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@Path("/ui")
public class UiSessionResource {

    private final Template sessionExpired;
    private final Template error;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    @Inject
    UiSessionResource(
            @Location("ui/session-expired.html") Template sessionExpired,
            @Location("ui/error.html") Template error,
            UiCsrf csrf,
            RoutingContext routingContext) {
        this.sessionExpired = sessionExpired;
        this.error = error;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Path("session-expired")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance sessionExpiredPage() {
        return sessionExpired.instance();
    }

    @GET
    @Path("error")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance errorPage(@QueryParam("message") String message) {
        TemplateInstance page = error.data("message", message == null || message.isBlank() ? "Something went wrong." : message);
        return UiTemplateSupport.withCsrf(page, routingContext, csrf);
    }
}
