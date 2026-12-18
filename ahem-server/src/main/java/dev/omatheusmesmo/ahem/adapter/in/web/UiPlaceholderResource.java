package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@Path("/ui")
public class UiPlaceholderResource {

    private final Template placeholder;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    @Inject
    UiPlaceholderResource(
            @Location("ui/placeholder.html") Template placeholder,
            UiCsrf csrf,
            RoutingContext routingContext) {
        this.placeholder = placeholder;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Path("tasks")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance tasks() {
        return screen("tasks", "Tasks", "17");
    }

    @GET
    @Path("metrics")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance metrics() {
        return screen("metrics", "Metrics", "17");
    }

    private TemplateInstance screen(String active, String title, String issue) {
        TemplateInstance page = placeholder.data("active", active, "title", title, "notice", "Coming with #" + issue);
        return UiTemplateSupport.withCsrf(page, routingContext, csrf);
    }
}
