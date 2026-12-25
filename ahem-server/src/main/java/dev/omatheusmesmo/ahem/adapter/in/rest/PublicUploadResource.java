package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.io.InputStream;
import java.net.URI;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.ClientAddressResolver;
import dev.omatheusmesmo.ahem.api.MediaAssetResponse;
import dev.omatheusmesmo.ahem.application.media.MediaService.UploadOutcome;
import dev.omatheusmesmo.ahem.application.media.MediaUploads;
import io.vertx.core.http.HttpServerRequest;

/**
 * Anonymous on purpose: the signed ticket in the path is the only authorization. The body is the file itself and is
 * streamed, never held in memory.
 */
@Path("/public/uploads")
public class PublicUploadResource {

    private final MediaUploads uploads;

    public PublicUploadResource(MediaUploads uploads) {
        this.uploads = uploads;
    }

    @PUT
    @Path("/{ticket}")
    @Consumes(MediaType.WILDCARD)
    @Produces(MediaType.APPLICATION_JSON)
    public RestResponse<MediaAssetResponse> upload(
            @PathParam("ticket") String ticket,
            HttpServerRequest request,
            InputStream body) {
        UploadOutcome outcome = uploads.redeem(ticket, request.getHeader(HttpHeaders.CONTENT_LENGTH), body,
                ClientAddressResolver.resolve(request));
        MediaAssetResponse response = MediaResource.toResponse(outcome.asset());
        if (outcome.created()) {
            return RestResponse.ResponseBuilder
                    .<MediaAssetResponse> created(URI.create("/api/v1/media/" + response.id()))
                    .entity(response)
                    .build();
        }
        return RestResponse.ok(response);
    }
}
