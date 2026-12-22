package dev.omatheusmesmo.ahem.mcp;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import dev.omatheusmesmo.ahem.api.AccountHealthResponse;
import dev.omatheusmesmo.ahem.api.AgendaResponse;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsRequest;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsResponse;
import dev.omatheusmesmo.ahem.api.AuditEventResponse;
import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.api.CalendarResponse;
import dev.omatheusmesmo.ahem.api.CompositionApplyRequest;
import dev.omatheusmesmo.ahem.api.CompositionApplyResponse;
import dev.omatheusmesmo.ahem.api.CompositionPreviewResponse;
import dev.omatheusmesmo.ahem.api.CompositionRequest;
import dev.omatheusmesmo.ahem.api.CompositionResponse;
import dev.omatheusmesmo.ahem.api.KitImportPathRequest;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.api.LockdownResponse;
import dev.omatheusmesmo.ahem.api.ManualTaskResponse;
import dev.omatheusmesmo.ahem.api.MetricSnapshotResponse;
import dev.omatheusmesmo.ahem.api.PostResponse;
import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.api.PublicationPageResponse;
import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.PublicationScheduleRequest;
import dev.omatheusmesmo.ahem.api.PublicationUpdateRequest;
import dev.omatheusmesmo.ahem.api.SeriesMetricsResponse;
import dev.omatheusmesmo.ahem.api.SeriesResponse;

@RegisterRestClient(configKey = "ahem-api")
@RegisterProvider(value = McpProxyClientFilter.class, priority = Priorities.USER + 100)
@Path("/api/v1")
@Produces(MediaType.APPLICATION_JSON)
public interface AhemServerClient {

    @GET
    @Path("/accounts/health")
    List<AccountHealthResponse> accountHealth(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @GET
    @Path("/series")
    List<SeriesResponse> listSeries(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @GET
    @Path("/series/{slug}")
    SeriesResponse getSeries(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug);

    @GET
    @Path("/series/{slug}/calendar")
    CalendarResponse calendar(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            @QueryParam("from") LocalDate from,
            @QueryParam("to") LocalDate to);

    @POST
    @Path("/series/{slug}/calendar/validate")
    List<CalendarFindingResponse> validateCalendar(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            @QueryParam("from") LocalDate from,
            @QueryParam("to") LocalDate to);

    @POST
    @Path("/series/{slug}/calendar/apply-default-slots")
    @Consumes(MediaType.APPLICATION_JSON)
    ApplyDefaultSlotsResponse applyDefaultSlots(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            ApplyDefaultSlotsRequest request);

    @GET
    @Path("/series/{slug}/posts")
    List<PostResponse> listPosts(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @GET
    @Path("/posts/{id}/composition")
    CompositionResponse getComposition(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id);

    @PUT
    @Path("/posts/{id}/composition")
    @Consumes(MediaType.APPLICATION_JSON)
    CompositionResponse saveComposition(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id,
            CompositionRequest request);

    @POST
    @Path("/posts/{id}/composition/preview")
    @Consumes(MediaType.APPLICATION_JSON)
    CompositionPreviewResponse previewComposition(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id,
            CompositionRequest request);

    @POST
    @Path("/posts/{id}/composition/apply")
    @Consumes(MediaType.APPLICATION_JSON)
    CompositionApplyResponse applyComposition(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id,
            CompositionApplyRequest request);

    @GET
    @Path("/publications")
    PublicationPageResponse listPublications(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("status") String status,
            @QueryParam("network") String network,
            @QueryParam("accountId") UUID accountId,
            @QueryParam("series") String seriesSlug,
            @QueryParam("from") String from,
            @QueryParam("to") String to,
            @QueryParam("cursor") String cursor,
            @QueryParam("size") int size);

    @GET
    @Path("/publications/{id}")
    PublicationResponse getPublication(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id);

    @POST
    @Path("/publications")
    @Consumes(MediaType.APPLICATION_JSON)
    PublicationResponse createPublication(
            @HeaderParam("Authorization") String authorization,
            PublicationCreateRequest request);

    @PATCH
    @Path("/publications/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    PublicationResponse updatePublication(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id,
            @HeaderParam("If-Match") String ifMatch,
            PublicationUpdateRequest request);

    @POST
    @Path("/publications/{id}/schedule")
    @Consumes(MediaType.APPLICATION_JSON)
    PublicationResponse schedulePublication(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id,
            PublicationScheduleRequest request);

    @POST
    @Path("/publications/{id}/cancel")
    PublicationResponse cancelPublication(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id);

    @POST
    @Path("/publications/{id}/approve")
    PublicationResponse approvePublication(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id,
            @QueryParam("force") boolean force);

    @POST
    @Path("/kits/import-path")
    @Consumes(MediaType.APPLICATION_JSON)
    KitImportResponse importKitPath(
            @HeaderParam("Authorization") String authorization,
            KitImportPathRequest request,
            @QueryParam("dryRun") boolean dryRun);

    @GET
    @Path("/series/{slug}/metrics")
    SeriesMetricsResponse seriesMetrics(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug);

    @GET
    @Path("/publications/{id}/metrics")
    List<MetricSnapshotResponse> publicationMetrics(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id);

    @GET
    @Path("/tasks")
    List<ManualTaskResponse> listTasks(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("status") String status,
            @QueryParam("series") String series,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @GET
    @Path("/series/{slug}/agenda")
    AgendaResponse agenda(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            @QueryParam("lang") String lang);

    @GET
    @Path("/admin/audit")
    List<AuditEventResponse> listAuditEvents(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @GET
    @Path("/admin/lockdown")
    LockdownResponse lockdown(@HeaderParam("Authorization") String authorization);
}
