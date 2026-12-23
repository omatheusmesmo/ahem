package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.application.limits.LimitsService;
import dev.omatheusmesmo.ahem.application.security.LockdownService;
import dev.omatheusmesmo.ahem.application.web.DashboardService;
import dev.omatheusmesmo.ahem.domain.Lockdown;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/ui/dashboard")
public class UiDashboardResource {

    private final Template dashboard;
    private final DashboardService dashboardService;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;
    private final LockdownService lockdown;

    private final CurrentActor currentActor;
    private final LimitsService limits;

    @Inject
    UiDashboardResource(
            @Location("ui/dashboard.html") Template dashboard,
            DashboardService dashboardService,
            UiCsrf csrf,
            RoutingContext routingContext,
            LockdownService lockdown, CurrentActor currentActor, LimitsService limits) {
        this.limits = limits;
        this.currentActor = currentActor;
        this.dashboard = dashboard;
        this.dashboardService = dashboardService;
        this.csrf = csrf;
        this.routingContext = routingContext;
        this.lockdown = lockdown;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance dashboard(@QueryParam("flash") String flash) {
        DashboardService.DashboardView view = dashboardService.snapshot(currentActor.userId());
        Lockdown state = lockdown.current();
        TemplateInstance page = dashboard
                .data("active", "dashboard")
                .data("flash", flash == null || flash.isBlank() ? null : flash)
                .data("statusCounts", view.counts())
                .data("upcoming", view.upcoming())
                .data("published", view.published())
                .data("accounts", view.attention())
                .data("calendarErrors", view.calendarErrors())
                .data("noAccounts", limits.usageOf(currentActor.userId()).accounts() == 0)
                .data("hasAccounts", view.hasAccounts())
                .data("firstPost", view.hasAccounts() && !view.hasPosts()
                        && currentActor.roleNames().contains(Roles.EDITOR))
                .data("lockedDown", state.active())
                .data("lockedSince", state.active() ? state.enteredAt().toString() : "");
        return UiTemplateSupport.withCsrf(page, routingContext, csrf);
    }
}
