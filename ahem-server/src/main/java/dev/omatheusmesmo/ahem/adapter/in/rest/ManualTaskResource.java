package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.ManualTaskResponse;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.ManualTaskStatus;
import dev.omatheusmesmo.ahem.domain.PostLink;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/tasks")
@Produces(MediaType.APPLICATION_JSON)
public class ManualTaskResource {

    private final ManualTasks manualTasks;

    private final CurrentActor currentActor;

    public ManualTaskResource(ManualTasks manualTasks, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.manualTasks = manualTasks;
    }

    @GET
    @RolesAllowed(Roles.READER)
    public List<ManualTaskResponse> list(
            @QueryParam("status") String rawStatus,
            @QueryParam("series") String seriesSlug,
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("50") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        ManualTaskStatus status = parseStatus(rawStatus);
        String series = seriesSlug == null || seriesSlug.isBlank() ? null : seriesSlug.strip();
        return manualTasks.list(currentActor.userId(), status, series, new PageRequest(page, size)).stream()
                .map(ManualTaskResource::toResponse)
                .toList();
    }

    @POST
    @Path("/{id}/complete")
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<ManualTaskResponse> complete(@PathParam("id") UUID id) {
        return RestResponse.ok(toResponse(manualTasks.complete(currentActor.userId(), id)));
    }

    @POST
    @Path("/{id}/dismiss")
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<ManualTaskResponse> dismiss(@PathParam("id") UUID id) {
        return RestResponse.ok(toResponse(manualTasks.dismiss(currentActor.userId(), id)));
    }

    static ManualTaskResponse toResponse(ManualTask task) {
        return new ManualTaskResponse(
                task.id(),
                task.publicationId(),
                task.kind(),
                task.title(),
                task.instructions(),
                PostLink.safeOnAnyNetwork(task.link()),
                task.status().name(),
                task.createdAt(),
                task.completedAt());
    }

    private static ManualTaskStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return ManualTaskStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new DomainException("Invalid task status: " + raw);
        }
    }
}
