package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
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

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.api.MediaAssetResponse;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.media.MediaContent;
import dev.omatheusmesmo.ahem.application.media.MediaService;
import dev.omatheusmesmo.ahem.application.media.MediaService.UploadOutcome;
import dev.omatheusmesmo.ahem.application.media.MediaVariantContent;
import dev.omatheusmesmo.ahem.application.media.MediaVariantService;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/media")
public class MediaResource {

    private static final int STREAM_CHUNK_SIZE = 8192;

    private final MediaService mediaService;
    private final MediaVariantService mediaVariantService;

    private final CurrentActor currentActor;

    public MediaResource(MediaService mediaService, MediaVariantService mediaVariantService, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.mediaService = mediaService;
        this.mediaVariantService = mediaVariantService;
    }

    @POST
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    @RolesAllowed(Roles.EDITOR)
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
    public RestResponse<StreamingOutput> content(
            @PathParam("id") UUID id,
            @HeaderParam("Range") String rangeHeader) throws IOException {
        MediaContent resolved = mediaService.resolveContent(currentActor.userId(), id)
                .orElseThrow(() -> new ResourceNotFoundException("There is no media asset " + id));
        java.nio.file.Path file = resolved.file();
        long totalSize = Files.size(file);

        if (rangeHeader == null || rangeHeader.isBlank()) {
            StreamingOutput output = streamRange(file, 0, totalSize);
            return RestResponse.ResponseBuilder.ok(output)
                    .header("Accept-Ranges", "bytes")
                    .header(HttpHeaders.CONTENT_TYPE, resolved.asset().contentType())
                    .header(HttpHeaders.CONTENT_LENGTH, totalSize)
                    .build();
        }

        Optional<ByteRange> parsed = parseRange(rangeHeader, totalSize);
        if (parsed.isEmpty()) {
            return RestResponse.ResponseBuilder.<StreamingOutput> create(RestResponse.Status.REQUESTED_RANGE_NOT_SATISFIABLE)
                    .header("Content-Range", "bytes */" + totalSize)
                    .build();
        }
        ByteRange range = parsed.get();
        long length = range.end() - range.start() + 1;
        StreamingOutput output = streamRange(file, range.start(), length);
        return RestResponse.ResponseBuilder.create(RestResponse.Status.PARTIAL_CONTENT, output)
                .header("Accept-Ranges", "bytes")
                .header(HttpHeaders.CONTENT_TYPE, resolved.asset().contentType())
                .header(HttpHeaders.CONTENT_LENGTH, length)
                .header("Content-Range", "bytes " + range.start() + "-" + range.end() + "/" + totalSize)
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
        StreamingOutput output = streamRange(content.file(), 0, size);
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

    private static StreamingOutput streamRange(java.nio.file.Path file, long start, long length) {
        return (OutputStream output) -> {
            byte[] buffer = new byte[STREAM_CHUNK_SIZE];
            ByteBuffer byteBuffer = ByteBuffer.wrap(buffer);
            long remaining = length;
            long position = start;
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
                while (remaining > 0) {
                    byteBuffer.clear();
                    int limit = (int) Math.min(buffer.length, remaining);
                    byteBuffer.limit(limit);
                    int read = channel.read(byteBuffer, position);
                    if (read < 0) {
                        break;
                    }
                    output.write(buffer, 0, read);
                    position += read;
                    remaining -= read;
                }
            }
        };
    }

    private static Optional<ByteRange> parseRange(String header, long totalSize) {
        String trimmed = header.strip();
        if (!trimmed.startsWith("bytes=") || totalSize <= 0) {
            return Optional.empty();
        }
        String spec = trimmed.substring("bytes=".length()).strip();
        if (spec.contains(",")) {
            return Optional.empty();
        }
        int dash = spec.indexOf('-');
        if (dash < 0) {
            return Optional.empty();
        }
        String startPart = spec.substring(0, dash).strip();
        String endPart = spec.substring(dash + 1).strip();
        try {
            if (startPart.isEmpty()) {
                if (endPart.isEmpty()) {
                    return Optional.empty();
                }
                long suffixLength = Long.parseLong(endPart);
                if (suffixLength <= 0) {
                    return Optional.empty();
                }
                long start = Math.max(0, totalSize - suffixLength);
                return Optional.of(new ByteRange(start, totalSize - 1));
            }
            long start = Long.parseLong(startPart);
            if (start < 0 || start >= totalSize) {
                return Optional.empty();
            }
            long end = endPart.isEmpty() ? totalSize - 1 : Math.min(Long.parseLong(endPart), totalSize - 1);
            if (end < start) {
                return Optional.empty();
            }
            return Optional.of(new ByteRange(start, end));
        } catch (NumberFormatException ignored) {
            return Optional.empty();
        }
    }

    private static MediaAssetResponse toResponse(MediaAsset asset) {
        return new MediaAssetResponse(
                asset.id(),
                asset.sha256(),
                asset.originalFilename(),
                asset.contentType(),
                asset.sizeBytes(),
                asset.width(),
                asset.height(),
                asset.durationMs(),
                asset.createdAt());
    }

    private record ByteRange(long start, long end) {
    }
}
