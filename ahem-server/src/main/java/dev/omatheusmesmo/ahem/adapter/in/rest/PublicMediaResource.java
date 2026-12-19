package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;
import java.util.Optional;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.HEAD;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.StreamingOutput;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.application.media.PublicMediaNotFoundException;
import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks;
import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks.ServedPublicMedia;
import io.vertx.core.http.HttpServerRequest;

@Path("/public/media")
public class PublicMediaResource {

    private static final int STREAM_CHUNK_SIZE = 8192;
    private static final String CACHE_CONTROL = "private, no-store";
    private static final String ROBOTS = "noindex";

    private final PublicMediaLinks links;

    public PublicMediaResource(PublicMediaLinks links) {
        this.links = links;
    }

    @GET
    @Path("/{token}/{filename}")
    public RestResponse<StreamingOutput> get(
            @PathParam("token") String token,
            @PathParam("filename") String filename,
            @HeaderParam("Range") String rangeHeader,
            HttpServerRequest request) {
        return respond(token, filename, rangeHeader, request, true);
    }

    @HEAD
    @Path("/{token}/{filename}")
    public RestResponse<StreamingOutput> head(
            @PathParam("token") String token,
            @PathParam("filename") String filename,
            @HeaderParam("Range") String rangeHeader,
            HttpServerRequest request) {
        return respond(token, filename, rangeHeader, request, false);
    }

    private RestResponse<StreamingOutput> respond(String token, String filename, String rangeHeader,
            HttpServerRequest request, boolean includeBody) {
        if (filename == null || filename.isBlank()) {
            throw new PublicMediaNotFoundException();
        }
        ServedPublicMedia media = links.open(token, clientAddress(request))
                .orElseThrow(PublicMediaNotFoundException::new);
        long totalSize = media.sizeBytes();
        if (rangeHeader == null || rangeHeader.isBlank()) {
            RestResponse.ResponseBuilder<StreamingOutput> response = RestResponse.ResponseBuilder.ok();
            applyHeaders(response, media.contentType(), totalSize);
            if (includeBody) {
                response.entity(streamRange(media.file(), 0, totalSize));
            }
            return response.build();
        }
        Optional<ByteRange> parsed = parseRange(rangeHeader, totalSize);
        if (parsed.isEmpty()) {
            return RestResponse.ResponseBuilder.<StreamingOutput> create(
                    RestResponse.Status.REQUESTED_RANGE_NOT_SATISFIABLE)
                    .header("Content-Range", "bytes */" + totalSize)
                    .header(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL)
                    .header("X-Robots-Tag", ROBOTS)
                    .build();
        }
        ByteRange range = parsed.get();
        long length = range.end() - range.start() + 1;
        RestResponse.ResponseBuilder<StreamingOutput> partial = RestResponse.ResponseBuilder
                .create(RestResponse.Status.PARTIAL_CONTENT);
        applyHeaders(partial, media.contentType(), length);
        partial.header("Content-Range", "bytes " + range.start() + "-" + range.end() + "/" + totalSize);
        if (includeBody) {
            partial.entity(streamRange(media.file(), range.start(), length));
        }
        return partial.build();
    }

    private static void applyHeaders(RestResponse.ResponseBuilder<StreamingOutput> response, String contentType,
            long length) {
        response.header("Accept-Ranges", "bytes")
                .header(HttpHeaders.CONTENT_TYPE, contentType)
                .header(HttpHeaders.CONTENT_LENGTH, length)
                .header(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL)
                .header("X-Robots-Tag", ROBOTS);
    }

    private static String clientAddress(HttpServerRequest request) {
        if (request == null || request.remoteAddress() == null) {
            return "unknown";
        }
        String address = request.remoteAddress().hostAddress();
        if (address == null || address.isBlank()) {
            return "unknown";
        }
        return address;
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

    private record ByteRange(long start, long end) {
    }
}
