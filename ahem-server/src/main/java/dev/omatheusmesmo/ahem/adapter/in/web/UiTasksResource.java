package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.web.ManualMetricFormParser.ParsedManualMetrics;
import dev.omatheusmesmo.ahem.application.metrics.MetricsService;
import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.application.web.TasksUiService;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/ui/tasks")
public class UiTasksResource {

    private final Template tasksTemplate;
    private final TasksUiService views;
    private final ManualTasks manualTasks;
    private final MetricsService metricsService;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    private final CurrentActor currentActor;

    @Inject
    UiTasksResource(
            @Location("ui/tasks.html") Template tasksTemplate,
            TasksUiService views,
            ManualTasks manualTasks,
            MetricsService metricsService,
            UiCsrf csrf,
            RoutingContext routingContext, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.tasksTemplate = tasksTemplate;
        this.views = views;
        this.manualTasks = manualTasks;
        this.metricsService = metricsService;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(
            @QueryParam("series") String series,
            @QueryParam("flash") String flash) {
        return renderPage(series, UiNotice.text(flash), UiForm.NONE);
    }

    @RolesAllowed(Roles.EDITOR)
    @POST
    @Path("{id}/complete")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response complete(
            @PathParam("id") UUID id,
            @FormParam("series") String series,
            @FormParam("csrf-token") String token) {
        csrf.require(routingContext, token);
        manualTasks.complete(currentActor.userId(), id);
        return UiWebFlash.redirect(tasksUrl(series), UiNotice.TASK_DONE);
    }

    @RolesAllowed(Roles.EDITOR)
    @POST
    @Path("{id}/dismiss")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response dismiss(
            @PathParam("id") UUID id,
            @FormParam("series") String series,
            @FormParam("csrf-token") String token) {
        csrf.require(routingContext, token);
        manualTasks.dismiss(currentActor.userId(), id);
        return UiWebFlash.redirect(tasksUrl(series), UiNotice.TASK_DISMISSED);
    }

    @RolesAllowed(Roles.EDITOR)
    @POST
    @Path("{id}/metrics")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public Response saveLinkedInMetrics(
            @PathParam("id") UUID id,
            @FormParam("series") String series,
            @FormParam("impressions") String impressions,
            @FormParam("likes") String likes,
            @FormParam("comments") String comments,
            @FormParam("reposts") String reposts,
            @FormParam("saves") String saves,
            @FormParam("linkClicks") String linkClicks,
            @FormParam("profileVisits") String profileVisits,
            @FormParam("follows") String follows,
            @FormParam("videoViews") String videoViews,
            @FormParam("avgWatchSeconds") String avgWatchSeconds,
            @FormParam("note") String note,
            @FormParam("csrf-token") String token) {
        csrf.require(routingContext, token);
        try {
            ParsedManualMetrics parsed = ManualMetricFormParser.parse(
                    impressions, likes, comments, reposts, saves,
                    profileVisits, follows, linkClicks, videoViews, avgWatchSeconds, note);
            ManualTask task = manualTasks.getById(currentActor.userId(), id);
            metricsService.saveManual(currentActor.userId(), task.publicationId(), null, parsed.values(), parsed.note());
            return UiWebFlash.redirect(tasksUrl(series), UiNotice.LINKEDIN_METRICS_SAVED);
        } catch (IllegalArgumentException | DomainException invalid) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .type(MediaType.TEXT_HTML)
                    .entity(renderPage(series, null, UiForm.of(id,
                            UiForm.pairs("impressions", impressions, "likes", likes, "comments", comments,
                                    "reposts", reposts, "saves", saves, "linkClicks", linkClicks, "profileVisits",
                                    profileVisits, "follows", follows, "videoViews", videoViews,
                                    "avgWatchSeconds", avgWatchSeconds, "note", note),
                            ManualMetricFormParser.fieldOf(invalid), invalid.getMessage())))
                    .build();
        }
    }

    private TemplateInstance renderPage(String series, String flash, UiForm form) {
        TasksUiService.Page page = views.build(currentActor.userId(), series);
        TemplateInstance rendered = tasksTemplate
                .data("active", "tasks")
                .data("flash", flash)
                .data("form", form)
                .data("page", page);
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    private static String tasksUrl(String series) {
        if (series == null || series.isBlank()) {
            return "/ui/tasks";
        }
        return "/ui/tasks?series=" + URLEncoder.encode(series.strip(), StandardCharsets.UTF_8);
    }
}
