package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.ManualMetricsRequest;
import dev.omatheusmesmo.ahem.api.MetricSnapshotResponse;
import dev.omatheusmesmo.ahem.application.metrics.MetricsService;
import dev.omatheusmesmo.ahem.domain.MetricSnapshot;
import dev.omatheusmesmo.ahem.domain.MetricValues;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/publications/{id}/metrics")
@Produces(MediaType.APPLICATION_JSON)
public class PublicationMetricsResource {

    private final MetricsService metricsService;

    private final CurrentActor currentActor;

    public PublicationMetricsResource(MetricsService metricsService, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.metricsService = metricsService;
    }

    @GET
    @RolesAllowed(Roles.READER)
    public RestResponse<List<MetricSnapshotResponse>> list(@PathParam("id") UUID id) {
        List<MetricSnapshotResponse> snapshots = metricsService.listSnapshots(currentActor.userId(), id).stream()
                .map(PublicationMetricsResource::toResponse)
                .toList();
        return RestResponse.ok(snapshots);
    }

    @POST
    @Path("/collect")
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<MetricSnapshotResponse> collect(@PathParam("id") UUID id) {
        MetricSnapshot saved = metricsService.collectNow(currentActor.userId(), id);
        return RestResponse.status(RestResponse.Status.CREATED, toResponse(saved));
    }

    @PUT
    @Path("/manual")
    @Consumes(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<MetricSnapshotResponse> manual(
            @PathParam("id") UUID id,
            @Valid ManualMetricsRequest request) {
        MetricValues values = new MetricValues(
                request.impressions(),
                request.likes(),
                request.comments(),
                request.reposts(),
                request.saves(),
                request.profileVisits(),
                request.follows(),
                request.linkClicks(),
                request.videoViews(),
                request.avgWatchSeconds());
        MetricSnapshot saved = metricsService.saveManual(currentActor.userId(), id, request.hoursAfterPublish(), values,
                request.note());
        return RestResponse.ok(toResponse(saved));
    }

    private static MetricSnapshotResponse toResponse(MetricSnapshot snapshot) {
        MetricValues values = snapshot.values();
        return new MetricSnapshotResponse(
                snapshot.id(),
                snapshot.publicationId(),
                snapshot.capturedAt(),
                snapshot.hoursAfterPublish(),
                values.impressions(),
                values.likes(),
                values.comments(),
                values.reposts(),
                values.saves(),
                values.profileVisits(),
                values.follows(),
                values.linkClicks(),
                values.videoViews(),
                values.avgWatchSeconds(),
                snapshot.source().name(),
                snapshot.note());
    }
}
