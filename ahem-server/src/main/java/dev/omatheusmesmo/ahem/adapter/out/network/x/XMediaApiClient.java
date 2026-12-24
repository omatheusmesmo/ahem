package dev.omatheusmesmo.ahem.adapter.out.network.x;

import java.io.File;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.RestForm;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;

@RegisterRestClient(configKey = "x-media")
@RegisterProvider(OutboundRequestLoggingFilter.class)
@Path("/2")
public interface XMediaApiClient {

    @POST
    @Path("/media/upload/initialize")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    InitializeResponse initialize(
            @HeaderParam("Authorization") String authorization,
            InitializeRequest body);

    @POST
    @Path("/media/upload/{mediaId}/append")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    void append(
            @HeaderParam("Authorization") String authorization,
            @PathParam("mediaId") String mediaId,
            @RestForm("segment_index") int segmentIndex,
            @RestForm("media") File segment);

    @POST
    @Path("/media/upload/{mediaId}/finalize")
    @Produces(MediaType.APPLICATION_JSON)
    FinalizeResponse finalizeUpload(
            @HeaderParam("Authorization") String authorization,
            @PathParam("mediaId") String mediaId);

    @GET
    @Path("/media/upload")
    @Produces(MediaType.APPLICATION_JSON)
    StatusResponse status(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("command") String command,
            @QueryParam("media_id") String mediaId);

    @JqMapped
    record InitializeRequest(
            @JqName("media_type") String mediaType,
            @JqName("total_bytes") long totalBytes,
            @JqName("media_category") String mediaCategory) {
    }

    record InitializeResponse(InitializeData data) {
    }

    @JqMapped
    record InitializeData(
            String id,
            @JqName("media_key") String mediaKey,
            @JqName("expires_after_secs") Long expiresAfterSecs) {
    }

    record FinalizeResponse(MediaData data) {
    }

    record StatusResponse(MediaData data) {
    }

    /**
     * The media object of the finalize and status responses. X puts {@code processing_info} inside {@code data},
     * and leaves it out when the media needs no processing.
     */
    @JqMapped
    record MediaData(
            String id,
            @JqName("processing_info") ProcessingInfo processingInfo) {

        static ProcessingInfo processingOf(MediaData data) {
            return data == null ? null : data.processingInfo();
        }
    }

    @JqMapped
    record ProcessingInfo(
            String state,
            @JqName("check_after_secs") Long checkAfterSecs) {
    }
}
