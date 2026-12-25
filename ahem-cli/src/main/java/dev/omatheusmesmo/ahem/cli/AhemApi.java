package dev.omatheusmesmo.ahem.cli;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.api.AccountConnectResponse;
import dev.omatheusmesmo.ahem.api.AccountHealthResponse;
import dev.omatheusmesmo.ahem.api.AccountResponse;
import dev.omatheusmesmo.ahem.api.AgendaResponse;
import dev.omatheusmesmo.ahem.api.ApiKeyCreateRequest;
import dev.omatheusmesmo.ahem.api.ApiKeyCreatedResponse;
import dev.omatheusmesmo.ahem.api.ApiKeyResponse;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsRequest;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsResponse;
import dev.omatheusmesmo.ahem.api.AuditEventResponse;
import dev.omatheusmesmo.ahem.api.BulkApproveRequest;
import dev.omatheusmesmo.ahem.api.BulkApproveResponse;
import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.api.CalendarResponse;
import dev.omatheusmesmo.ahem.api.InfoResponse;
import dev.omatheusmesmo.ahem.api.InvitationCreateRequest;
import dev.omatheusmesmo.ahem.api.InvitationCreatedResponse;
import dev.omatheusmesmo.ahem.api.InvitationResponse;
import dev.omatheusmesmo.ahem.api.KitImportRequest;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.api.LockdownRequest;
import dev.omatheusmesmo.ahem.api.LockdownResponse;
import dev.omatheusmesmo.ahem.api.ManualMetricsRequest;
import dev.omatheusmesmo.ahem.api.ManualTaskResponse;
import dev.omatheusmesmo.ahem.api.MediaAssetResponse;
import dev.omatheusmesmo.ahem.api.MetricSnapshotResponse;
import dev.omatheusmesmo.ahem.api.MetricsComparisonResponse;
import dev.omatheusmesmo.ahem.api.NetworkAppRequest;
import dev.omatheusmesmo.ahem.api.NetworkAppResponse;
import dev.omatheusmesmo.ahem.api.PastedTokenRequest;
import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.api.PublicationPageResponse;
import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.PublicationScheduleRequest;
import dev.omatheusmesmo.ahem.api.PublicationUpdateRequest;
import dev.omatheusmesmo.ahem.api.PublishingRulesResponse;
import dev.omatheusmesmo.ahem.api.SeriesCreateRequest;
import dev.omatheusmesmo.ahem.api.SeriesMetricsResponse;
import dev.omatheusmesmo.ahem.api.SeriesResponse;
import dev.omatheusmesmo.ahem.api.SeriesShiftRequest;
import dev.omatheusmesmo.ahem.api.SeriesShiftResponse;
import dev.omatheusmesmo.ahem.api.SeriesUpdateRequest;
import dev.omatheusmesmo.ahem.api.UserResponse;
import dev.omatheusmesmo.ahem.api.UserSettingsRequest;
import dev.omatheusmesmo.ahem.api.UserSettingsResponse;
import dev.omatheusmesmo.ahem.api.WebSessionResponse;
import dev.omatheusmesmo.ahem.client.CompositionApi;
import dev.omatheusmesmo.ahem.client.IdentityApi;

@RegisterRestClient(configKey = "ahem-api")
@Path("/api/v1")
@Produces(MediaType.APPLICATION_JSON)
public interface AhemApi extends IdentityApi, CompositionApi {

    @GET
    @Path("/info")
    InfoResponse info(@HeaderParam("Authorization") String authorization);

    @GET
    @Path("/rules")
    PublishingRulesResponse publishingRules(@HeaderParam("Authorization") String authorization);

    @GET
    @Path("/accounts")
    List<AccountResponse> accounts(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @GET
    @Path("/accounts/health")
    List<AccountHealthResponse> accountHealth(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @GET
    @Path("/accounts/{id}")
    AccountResponse account(@HeaderParam("Authorization") String authorization, @PathParam("id") UUID id);

    @POST
    @Path("/accounts/connect/{network}")
    AccountConnectResponse connect(@HeaderParam("Authorization") String authorization,
            @PathParam("network") String network);

    @POST
    @Path("/accounts/connect/{network}/token")
    AccountResponse connectWithToken(@HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp, @PathParam("network") String network, PastedTokenRequest request);

    @DELETE
    @Path("/accounts/{id}")
    void removeAccount(@HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp, @PathParam("id") UUID id);

    @POST
    @Path("/media")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    MediaAssetResponse upload(@HeaderParam("Authorization") String authorization,
            @HeaderParam("Content-Type") String contentType, InputStream body);

    /**
     * Uploads one file. The body is an {@link InputStream} because the client reads it on a worker thread, while it
     * reads and encodes a {@code @RestForm} file on the event loop without returning until the socket is full.
     */
    default MediaAssetResponse upload(String authorization, File file) {
        MultipartFile multipart = MultipartFile.of("file", file.toPath());
        try (InputStream body = multipart.open()) {
            return upload(authorization, multipart.contentType(), body);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @GET
    @Path("/media/list")
    List<MediaAssetResponse> listMedia(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @GET
    @Path("/media")
    MediaAssetResponse findBySha256(@HeaderParam("Authorization") String authorization,
            @QueryParam("sha256") String sha256);

    @GET
    @Path("/media/{id}")
    MediaAssetResponse media(@HeaderParam("Authorization") String authorization, @PathParam("id") UUID id);

    @GET
    @Path("/series")
    List<SeriesResponse> series(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @GET
    @Path("/series/{slug}")
    SeriesResponse series(@HeaderParam("Authorization") String authorization, @PathParam("slug") String slug);

    @POST
    @Path("/series")
    @Consumes(MediaType.APPLICATION_JSON)
    SeriesResponse createSeries(@HeaderParam("Authorization") String authorization, SeriesCreateRequest request);

    @PATCH
    @Path("/series/{slug}")
    @Consumes(MediaType.APPLICATION_JSON)
    SeriesResponse updateSeries(@HeaderParam("Authorization") String authorization, @PathParam("slug") String slug,
            SeriesUpdateRequest request);

    @POST
    @Path("/series/{slug}/shift")
    @Consumes(MediaType.APPLICATION_JSON)
    SeriesShiftResponse shiftSeries(@HeaderParam("Authorization") String authorization, @PathParam("slug") String slug,
            SeriesShiftRequest request);

    @GET
    @Path("/publications")
    PublicationPageResponse publications(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("status") String status,
            @QueryParam("network") String network,
            @QueryParam("series") String series,
            @QueryParam("from") String from,
            @QueryParam("to") String to,
            @QueryParam("cursor") String cursor,
            @QueryParam("size") int size,
            @QueryParam("view") String view);

    @GET
    @Path("/publications/{id}")
    PublicationResponse publication(@HeaderParam("Authorization") String authorization, @PathParam("id") UUID id);

    @POST
    @Path("/publications")
    @Consumes(MediaType.APPLICATION_JSON)
    PublicationResponse createPublication(@HeaderParam("Authorization") String authorization,
            PublicationCreateRequest request);

    @PATCH
    @Path("/publications/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    PublicationResponse updatePublication(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("If-Match") String ifMatch,
            @PathParam("id") UUID id,
            PublicationUpdateRequest request);

    @POST
    @Path("/publications/{id}/schedule")
    @Consumes(MediaType.APPLICATION_JSON)
    PublicationResponse schedulePublication(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id,
            PublicationScheduleRequest request);

    @POST
    @Path("/publications/{id}/approve")
    PublicationResponse approvePublication(
            @HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id,
            @QueryParam("version") long version,
            @QueryParam("force") boolean force);

    @POST
    @Path("/publications/{id}/unapprove")
    PublicationResponse unapprovePublication(@HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id);

    @POST
    @Path("/publications/{id}/cancel")
    PublicationResponse cancelPublication(@HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id);

    @POST
    @Path("/publications/{id}/retry")
    PublicationResponse retryPublication(@HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id);

    @POST
    @Path("/publications/{id}/publish-now")
    PublicationResponse publishNow(@HeaderParam("Authorization") String authorization, @PathParam("id") UUID id,
            @QueryParam("version") long version);

    @POST
    @Path("/publications/approve")
    @Consumes(MediaType.APPLICATION_JSON)
    BulkApproveResponse bulkApprove(@HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp, BulkApproveRequest request);

    @GET
    @Path("/series/{slug}/calendar")
    CalendarResponse calendar(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            @QueryParam("from") String from,
            @QueryParam("to") String to);

    @POST
    @Path("/series/{slug}/calendar/validate")
    List<CalendarFindingResponse> validateCalendar(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            @QueryParam("from") String from,
            @QueryParam("to") String to);

    @POST
    @Path("/series/{slug}/calendar/apply-default-slots")
    @Consumes(MediaType.APPLICATION_JSON)
    ApplyDefaultSlotsResponse applyDefaultSlots(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            ApplyDefaultSlotsRequest request);

    @POST
    @Path("/kits/import")
    @Consumes(MediaType.APPLICATION_JSON)
    KitImportResponse importKit(@HeaderParam("Authorization") String authorization, KitImportRequest request);

    @POST
    @Path("/api-keys")
    @Consumes(MediaType.APPLICATION_JSON)
    ApiKeyCreatedResponse createKey(@HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp,
            ApiKeyCreateRequest request);

    @GET
    @Path("/api-keys")
    List<ApiKeyResponse> keys(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @DELETE
    @Path("/api-keys/{id}")
    void revokeKey(@HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp, @PathParam("id") UUID id);

    @GET
    @Path("/publications/{id}/metrics")
    List<MetricSnapshotResponse> publicationMetrics(@HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id);

    @POST
    @Path("/publications/{id}/metrics/collect")
    MetricSnapshotResponse collectMetrics(@HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id);

    @PUT
    @Path("/publications/{id}/metrics/manual")
    @Consumes(MediaType.APPLICATION_JSON)
    MetricSnapshotResponse setManualMetrics(@HeaderParam("Authorization") String authorization,
            @PathParam("id") UUID id, ManualMetricsRequest request);

    @GET
    @Path("/series/{slug}/metrics")
    SeriesMetricsResponse seriesMetrics(@HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug);

    @GET
    @Path("/series/{slug}/metrics.csv")
    @Produces("text/csv")
    String seriesMetricsCsv(@HeaderParam("Authorization") String authorization, @PathParam("slug") String slug);

    @GET
    @Path("/series/{slug}/metrics/compare")
    MetricsComparisonResponse compareSeriesMetrics(@HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug, @QueryParam("by") String by);

    @GET
    @Path("/tasks")
    List<ManualTaskResponse> tasks(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("status") String status,
            @QueryParam("series") String series,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @POST
    @Path("/tasks/{id}/complete")
    ManualTaskResponse completeTask(@HeaderParam("Authorization") String authorization, @PathParam("id") UUID id);

    @POST
    @Path("/tasks/{id}/dismiss")
    ManualTaskResponse dismissTask(@HeaderParam("Authorization") String authorization, @PathParam("id") UUID id);

    @GET
    @Path("/series/{slug}/agenda")
    AgendaResponse agenda(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            @QueryParam("lang") String lang);

    @GET
    @Path("/series/{slug}/agenda")
    @Produces("text/markdown")
    String agendaMarkdown(
            @HeaderParam("Authorization") String authorization,
            @PathParam("slug") String slug,
            @QueryParam("lang") String lang);

    @GET
    @Path("/admin/sessions")
    List<WebSessionResponse> sessions(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("userId") UUID userId,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @DELETE
    @Path("/admin/sessions/{id}")
    void revokeSession(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp,
            @PathParam("id") UUID id);

    @GET
    @Path("/admin/audit")
    List<AuditEventResponse> audit(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @GET
    @Path("/admin/lockdown")
    LockdownResponse lockdown(@HeaderParam("Authorization") String authorization);

    @POST
    @Path("/admin/lockdown")
    @Consumes(MediaType.APPLICATION_JSON)
    LockdownResponse enterLockdown(@HeaderParam("Authorization") String authorization, LockdownRequest request);

    @GET
    @Path("/admin/users")
    List<UserResponse> users(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @POST
    @Path("/admin/users/{id}/disable")
    UserResponse disableUser(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp,
            @PathParam("id") UUID id);

    @DELETE
    @Path("/admin/users/{id}")
    RestResponse<Void> deleteUser(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp,
            @PathParam("id") UUID id);

    @POST
    @Path("/admin/users/{id}/enable")
    UserResponse enableUser(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp,
            @PathParam("id") UUID id);

    @POST
    @Path("/admin/invitations")
    @Consumes(MediaType.APPLICATION_JSON)
    InvitationCreatedResponse createInvitation(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp,
            InvitationCreateRequest request);

    @GET
    @Path("/admin/invitations")
    List<InvitationResponse> invitations(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("page") int page,
            @QueryParam("size") int size);

    @DELETE
    @Path("/admin/invitations/{id}")
    void revokeInvitation(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp,
            @PathParam("id") UUID id);

    @GET
    @Path("/me/network-apps")
    List<NetworkAppResponse> networkApps(@HeaderParam("Authorization") String authorization);

    @PUT
    @Path("/me/network-apps/{network}")
    @Consumes(MediaType.APPLICATION_JSON)
    NetworkAppResponse saveNetworkApp(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp,
            @PathParam("network") String network,
            NetworkAppRequest request);

    @DELETE
    @Path("/me/network-apps/{network}")
    void removeNetworkApp(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp,
            @PathParam("network") String network);

    @GET
    @Path("/me/settings")
    UserSettingsResponse settings(@HeaderParam("Authorization") String authorization);

    @PUT
    @Path("/me/settings")
    @Consumes(MediaType.APPLICATION_JSON)
    UserSettingsResponse saveSettings(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("X-Ahem-Totp") String totp,
            UserSettingsRequest request);
}
