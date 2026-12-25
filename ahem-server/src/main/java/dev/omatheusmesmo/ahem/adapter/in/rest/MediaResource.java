package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HEAD;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.StreamingOutput;

import org.jboss.resteasy.reactive.RestForm;
import org.jboss.resteasy.reactive.RestResponse;
import org.jboss.resteasy.reactive.multipart.FileUpload;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver.ActorInfo;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.MediaAssetResponse;
import dev.omatheusmesmo.ahem.api.MediaUploadTicketRequest;
import dev.omatheusmesmo.ahem.api.MediaUploadTicketResponse;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.media.MediaContent;
import dev.omatheusmesmo.ahem.application.media.MediaService;
import dev.omatheusmesmo.ahem.application.media.MediaService.UploadOutcome;
import dev.omatheusmesmo.ahem.application.media.MediaUploads;
import dev.omatheusmesmo.ahem.application.media.MediaUploads.IssuedUpload;
import dev.omatheusmesmo.ahem.application.media.MediaVariantContent;
import dev.omatheusmesmo.ahem.application.media.MediaVariantService;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaPurgedException;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/media")
public class MediaResource {

    private static final String TICKET_ISSUED = "MEDIA_UPLOAD_TICKET_ISSUED";

    private final MediaService mediaService;
    private final MediaVariantService mediaVariantService;

    private final CurrentActor currentActor;
    private final MediaUploads mediaUploads;
    private final AuditService audit;
    private final AuditActorResolver actors;

    public MediaResource(MediaService mediaService, MediaVariantService mediaVariantService, CurrentActor currentActor,
            MediaUploads mediaUploads, AuditService audit, AuditActorResolver actors) {
        this.currentActor = currentActor;
        this.mediaUploads = mediaUploads;
        this.audit = audit;
        this.actors = actors;
        this.mediaService = mediaService;
        this.mediaVariantService = mediaVariantService;
    }

    @POST
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    @DiskGuarded
    public RestResponse<MediaAssetResponse> upload(@RestForm("file") FileUpload file) throws IOException {
        if (file == null || file.uploadedFile() == null) {
            throw new BadRequestException("Missing multipart form field 'file'");
        }
        UploadOutcome outcome;
        try (InputStream stream = Files.newInputStream(file.uploadedFile())) {
            outcome = mediaService.upload(currentActor.userId(), stream, file.fileName());
        }
        MediaAssetResponse response = toResponse(outcome.asset());
        if (outcome.created()) {
            return RestResponse.ResponseBuilder
                    .<MediaAssetResponse> created(URI.create("/api/v1/media/" + response.id()))
                    .entity(response)
                    .build();
        }
        return RestResponse.ok(response);
    }

    @POST
    @Path("/upload-tickets")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
    public MediaUploadTicketResponse requestUpload(@NotNull @Valid MediaUploadTicketRequest request) {
        IssuedUpload issued = mediaUploads.issue(currentActor.userId(), request.filename(), request.sizeBytes(),
                request.sha256());
        if (issued.existing() != null) {
            return new MediaUploadTicketResponse(true, toResponse(issued.existing()), null, null, null);
        }
        ActorInfo actor = actors.current();
        audit.record(actor.actor(), actor.actorType(), TICKET_ISSUED,
                "sha256=" + request.sha256() + " size=" + request.sizeBytes(), "SUCCESS", actor.clientAddress());
        return new MediaUploadTicketResponse(false, null, issued.uploadUrl().toString(), "PUT", issued.expiresAt());
    }

    @GET
    @Path("/list")
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.READER)
    public List<MediaAssetResponse> list(
            @QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        return mediaService.list(currentActor.userId(), new PageRequest(page, size)).stream()
                .map(MediaResource::toResponse)
                .toList();
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.READER)
    public MediaAssetResponse findBySha256(@QueryParam("sha256") String sha256) {
        if (sha256 == null || sha256.isBlank()) {
            throw new BadRequestException("Query parameter 'sha256' is required");
        }
        return mediaService.findBySha256(currentActor.userId(), sha256)
                .map(MediaResource::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("There is no media asset for sha256 " + sha256));
    }

    @GET
    @Path("/{id}")
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.READER)
    public MediaAssetResponse get(@PathParam("id") UUID id) {
        return mediaService.findById(currentActor.userId(), id)
                .map(MediaResource::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("There is no media asset " + id));
    }

    @GET
    @Path("/{id}/content")
    @RolesAllowed(Roles.READER)
    public RestResponse<java.nio.file.Path> content(@PathParam("id") UUID id) {
        MediaContent resolved = resolveContent(id);
        return contentHeaders(RestResponse.ResponseBuilder.ok(resolved.file()), resolved).build();
    }

    @HEAD
    @Path("/{id}/content")
    @RolesAllowed(Roles.READER)
    public RestResponse<Void> contentHead(@PathParam("id") UUID id) throws IOException {
        MediaContent resolved = resolveContent(id);
        return contentHeaders(RestResponse.ResponseBuilder.<Void> ok(), resolved)
                .header(HttpHeaders.CONTENT_LENGTH, Files.size(resolved.file()))
                .build();
    }

    @POST
    @Path("/{id}/variants/jpeg")
    @Produces("image/jpeg")
    @RolesAllowed(Roles.EDITOR)
    public RestResponse<StreamingOutput> prepareInstagramJpeg(@PathParam("id") UUID id) throws IOException {
        MediaVariantContent content = mediaVariantService.prepareInstagramJpeg(currentActor.userId(), id)
                .orElseThrow(() -> new ResourceNotFoundException("There is no media asset " + id));
        long size = Files.size(content.file());
        StreamingOutput output = stream -> Files.copy(content.file(), stream);
        return RestResponse.ResponseBuilder.ok(output)
                .header(HttpHeaders.CONTENT_TYPE, content.contentType())
                .header(HttpHeaders.CONTENT_LENGTH, size)
                .build();
    }

    @DELETE
    @Path("/{id}")
    @RolesAllowed(Roles.EDITOR)
    public void delete(@PathParam("id") UUID id) {
        if (!mediaService.delete(currentActor.userId(), id)) {
            throw new ResourceNotFoundException("There is no media asset " + id);
        }
    }

    private MediaContent resolveContent(UUID id) {
        return mediaService.resolveContent(currentActor.userId(), id)
                .orElseThrow(() -> new ResourceNotFoundException(mediaService.findById(currentActor.userId(), id)
                        .filter(MediaAsset::purged)
                        .map(asset -> new MediaPurgedException(id).getMessage())
                        .orElse("There is no media asset " + id)));
    }

    private static <T> RestResponse.ResponseBuilder<T> contentHeaders(RestResponse.ResponseBuilder<T> response,
            MediaContent resolved) {
        return response.header("Accept-Ranges", "bytes")
                .header(HttpHeaders.CONTENT_TYPE, resolved.asset().contentType());
    }

    static MediaAssetResponse toResponse(MediaAsset asset) {
        return new MediaAssetResponse(
                asset.id(),
                asset.sha256(),
                asset.originalFilename(),
                asset.contentType(),
                asset.sizeBytes(),
                asset.width(),
                asset.height(),
                asset.durationMs(),
                asset.createdAt(),
                asset.purgedAt());
    }
}
