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

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.web.ManualMetricFormParser.ParsedManualMetrics;
import dev.omatheusmesmo.ahem.application.metrics.MetricsRetryableException;
import dev.omatheusmesmo.ahem.application.metrics.MetricsService;
import dev.omatheusmesmo.ahem.application.web.MetricsUiService;
import dev.omatheusmesmo.ahem.application.web.MetricsUiService.CsvExport;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@Path("/ui/metrics")
public class UiMetricsResource {

    private static final String CSV_MEDIA_TYPE = "text/csv; charset=UTF-8";

    private final Template metricsTemplate;
    private final MetricsUiService views;
    private final MetricsService metricsService;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    private final CurrentActor currentActor;

    @Inject
    UiMetricsResource(
            @Location("ui/metrics.html") Template metricsTemplate,
            MetricsUiService views,
            MetricsService metricsService,
            UiCsrf csrf,
            RoutingContext routingContext, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.metricsTemplate = metricsTemplate;
        this.views = views;
        this.metricsService = metricsService;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(
            @QueryParam("series") String series,
            @QueryParam("groupBy") String groupBy,
            @QueryParam("flash") String flash,
            @QueryParam("error") String error) {
        return renderPage(series, groupBy, blankToNull(flash), blankToNull(error));
    }

    @GET
    @Path("csv")
    @Produces(CSV_MEDIA_TYPE)
    public RestResponse<String> downloadCsv(@QueryParam("series") String series) {
        CsvExport export = views.exportCsv(currentActor.userId(), series);
        String filename = "metrics-" + safeFilename(export.seriesSlug()) + ".csv";
        return RestResponse.ResponseBuilder.ok(export.content(), CSV_MEDIA_TYPE)
                .header("Content-Disposition", "attachment; filename=\"" + filename + "\"")
                .build();
    }

    @RolesAllowed(Roles.EDITOR)
    @POST
    @Path("{publicationId}/collect")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response collectNow(
            @PathParam("publicationId") UUID publicationId,
            @FormParam("series") String series,
            @FormParam("groupBy") String groupBy,
            @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        try {
            metricsService.collectNow(currentActor.userId(), publicationId);
            return UiWebFlash.redirect(metricsUrl(series, groupBy), "Metrics collected.");
        } catch (DomainException | MetricsRetryableException failure) {
            return UiWebFlash.redirect(metricsUrl(series, groupBy),
                    "Could not collect metrics: " + failure.getMessage());
        }
    }

    @RolesAllowed(Roles.EDITOR)
    @POST
    @Path("{publicationId}/manual")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public Response saveManual(
            @PathParam("publicationId") UUID publicationId,
            @FormParam("series") String series,
            @FormParam("groupBy") String groupBy,
            @FormParam("impressions") String impressions,
            @FormParam("likes") String likes,
            @FormParam("comments") String comments,
            @FormParam("reposts") String reposts,
            @FormParam("saves") String saves,
            @FormParam("profileVisits") String profileVisits,
            @FormParam("follows") String follows,
            @FormParam("linkClicks") String linkClicks,
            @FormParam("videoViews") String videoViews,
            @FormParam("avgWatchSeconds") String avgWatchSeconds,
            @FormParam("note") String note,
            @FormParam("csrf-token") String token) {
        if (!csrf.valid(routingContext, token)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        try {
            ParsedManualMetrics parsed = ManualMetricFormParser.parse(
                    impressions, likes, comments, reposts, saves,
                    profileVisits, follows, linkClicks, videoViews, avgWatchSeconds, note);
            metricsService.saveManual(currentActor.userId(), publicationId, null, parsed.values(), parsed.note());
            return UiWebFlash.redirect(metricsUrl(series, groupBy), "Manual metrics saved.");
        } catch (IllegalArgumentException | DomainException invalid) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .type(MediaType.TEXT_HTML)
                    .entity(renderPage(series, groupBy, null, invalid.getMessage()))
                    .build();
        }
    }

    private TemplateInstance renderPage(String series, String groupBy, String flash, String error) {
        MetricsUiService.Page page = views.build(currentActor.userId(), series, groupBy);
        TemplateInstance rendered = metricsTemplate
                .data("active", "metrics")
                .data("flash", flash)
                .data("error", error)
                .data("page", page);
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    private static String metricsUrl(String series, String groupBy) {
        StringBuilder url = new StringBuilder("/ui/metrics");
        String sep = "?";
        if (series != null && !series.isBlank()) {
            url.append(sep).append("series=").append(URLEncoder.encode(series.strip(), StandardCharsets.UTF_8));
            sep = "&";
        }
        if (groupBy != null && !groupBy.isBlank()) {
            url.append(sep).append("groupBy=").append(URLEncoder.encode(groupBy.strip(), StandardCharsets.UTF_8));
        }
        return url.toString();
    }

    private static String safeFilename(String slug) {
        return slug.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
