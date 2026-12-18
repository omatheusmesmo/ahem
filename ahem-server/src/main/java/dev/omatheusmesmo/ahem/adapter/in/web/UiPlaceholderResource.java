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
    @Path("calendar")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance calendar() {
        return screen("calendar", "Calendar", "17");
    }

    @GET
    @Path("publications")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance publications() {
        return screen("publications", "Publications", "17");
    }

    @GET
    @Path("accounts")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance accounts() {
        return screen("accounts", "Accounts", "17");
    }

    @GET
    @Path("import")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance kitImport() {
        return screen("import", "Import", "17");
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
