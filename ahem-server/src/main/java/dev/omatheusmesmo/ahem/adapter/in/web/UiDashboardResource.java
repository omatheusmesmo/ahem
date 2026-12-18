package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.application.web.DashboardService;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@Path("/ui/dashboard")
public class UiDashboardResource {

    private final Template dashboard;
    private final DashboardService dashboardService;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    @Inject
    UiDashboardResource(
            @Location("ui/dashboard.html") Template dashboard,
            DashboardService dashboardService,
            UiCsrf csrf,
            RoutingContext routingContext) {
        this.dashboard = dashboard;
        this.dashboardService = dashboardService;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance dashboard(@QueryParam("flash") String flash) {
        DashboardService.DashboardView view = dashboardService.snapshot();
        TemplateInstance page = dashboard
                .data("active", "dashboard")
                .data("flash", flash == null || flash.isBlank() ? null : flash)
                .data("statusCounts", view.counts())
                .data("upcoming", view.upcoming())
                .data("accounts", view.attention())
                .data("calendarErrors", view.calendarErrors());
        return UiTemplateSupport.withCsrf(page, routingContext, csrf);
    }
}
