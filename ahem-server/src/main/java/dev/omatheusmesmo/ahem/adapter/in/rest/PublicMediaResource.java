package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.HEAD;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.HttpHeaders;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.ClientAddressResolver;
import dev.omatheusmesmo.ahem.application.media.PublicMediaNotFoundException;
import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks;
import dev.omatheusmesmo.ahem.application.port.PublicMediaLinks.ServedPublicMedia;
import io.vertx.core.http.HttpServerRequest;

/**
 * Quarkus REST answers {@code Range} while it sends the file: one satisfiable range gets a 206, anything else gets the
 * whole file with a 200, which RFC 9110 allows. {@code HEAD} has its own method because Vert.x sets no
 * {@code Content-Length} on a {@code HEAD} response that sends a file.
 */
@Path("/public/media")
public class PublicMediaResource {

    private static final String CACHE_CONTROL = "private, no-store";
    private static final String ROBOTS = "noindex";

    private final PublicMediaLinks links;

    public PublicMediaResource(PublicMediaLinks links) {
        this.links = links;
    }

    @GET
    @Path("/{token}/{filename}")
    public RestResponse<java.nio.file.Path> get(
            @PathParam("token") String token,
            @PathParam("filename") String filename,
            HttpServerRequest request) {
        ServedPublicMedia media = open(token, filename, request);
        return headers(RestResponse.ResponseBuilder.ok(media.file()), media.contentType()).build();
    }

    @HEAD
    @Path("/{token}/{filename}")
    public RestResponse<Void> head(
            @PathParam("token") String token,
            @PathParam("filename") String filename,
            HttpServerRequest request) {
        ServedPublicMedia media = open(token, filename, request);
        return headers(RestResponse.ResponseBuilder.<Void> ok(), media.contentType())
                .header(HttpHeaders.CONTENT_LENGTH, media.sizeBytes())
                .build();
    }

    private ServedPublicMedia open(String token, String filename, HttpServerRequest request) {
        if (filename == null || filename.isBlank()) {
            throw new PublicMediaNotFoundException();
        }
        return links.open(token, ClientAddressResolver.resolve(request))
                .orElseThrow(PublicMediaNotFoundException::new);
    }

    private static <T> RestResponse.ResponseBuilder<T> headers(RestResponse.ResponseBuilder<T> response,
            String contentType) {
        return response.header("Accept-Ranges", "bytes")
                .header(HttpHeaders.CONTENT_TYPE, contentType)
                .header(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL)
                .header("X-Robots-Tag", ROBOTS);
    }
}
