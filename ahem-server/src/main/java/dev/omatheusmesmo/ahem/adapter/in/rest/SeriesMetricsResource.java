package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.MetricsComparisonResponse;
import dev.omatheusmesmo.ahem.api.SeriesMetricsResponse;
import dev.omatheusmesmo.ahem.application.metrics.MetricsCsv;
import dev.omatheusmesmo.ahem.application.metrics.MetricsService;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/series/{slug}")
public class SeriesMetricsResource {

    private final MetricsService metricsService;

    private final CurrentActor currentActor;

    public SeriesMetricsResource(MetricsService metricsService, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.metricsService = metricsService;
    }

    @GET
    @Path("/metrics")
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.READER)
    public RestResponse<SeriesMetricsResponse> metrics(@PathParam("slug") String slug) {
        return RestResponse.ok(metricsService.seriesMetrics(currentActor.userId(), slug));
    }

    @GET
    @Path("/metrics.csv")
    @Produces("text/csv;charset=UTF-8")
    @RolesAllowed(Roles.READER)
    public RestResponse<String> csv(@PathParam("slug") String slug) {
        String body = metricsService.seriesMetricsCsv(currentActor.userId(), slug);
        return RestResponse.ResponseBuilder.ok(body)
                .header("Content-Disposition", "attachment; filename=\"" + slug + "-metrics.csv\"")
                .header("X-Ahem-Derived-Metrics", MetricsCsv.DERIVED_METRICS_DISCLOSURE)
                .build();
    }

    @GET
    @Path("/metrics/compare")
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.READER)
    public RestResponse<MetricsComparisonResponse> compare(
            @PathParam("slug") String slug,
            @QueryParam("by") @DefaultValue("linkedin_format") String by) {
        return RestResponse.ok(metricsService.compare(currentActor.userId(), slug, by));
    }
}
