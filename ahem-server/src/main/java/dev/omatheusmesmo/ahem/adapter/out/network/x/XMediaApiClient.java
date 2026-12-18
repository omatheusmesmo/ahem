package dev.omatheusmesmo.ahem.adapter.out.network.x;

import java.nio.file.Path;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.RestForm;

import com.fasterxml.jackson.annotation.JsonProperty;

@RegisterRestClient(configKey = "x-api")
@jakarta.ws.rs.Path("/2")
public interface XMediaApiClient {

    @POST
    @jakarta.ws.rs.Path("/media/upload/initialize")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    InitializeResponse initialize(
            @HeaderParam("Authorization") String authorization,
            InitializeRequest body);

    @POST
    @jakarta.ws.rs.Path("/media/upload/{mediaId}/append")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    void append(
            @HeaderParam("Authorization") String authorization,
            @PathParam("mediaId") String mediaId,
            @RestForm("segment_index") int segmentIndex,
            @RestForm("media") Path segment);

    @POST
    @jakarta.ws.rs.Path("/media/upload/{mediaId}/finalize")
    @Produces(MediaType.APPLICATION_JSON)
    FinalizeResponse finalize(
            @HeaderParam("Authorization") String authorization,
            @PathParam("mediaId") String mediaId);

    @GET
    @jakarta.ws.rs.Path("/media/upload")
    @Produces(MediaType.APPLICATION_JSON)
    StatusResponse status(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("command") String command,
            @QueryParam("media_id") String mediaId);

    record InitializeRequest(
            @JsonProperty("media_type") String mediaType,
            @JsonProperty("total_bytes") long totalBytes,
            @JsonProperty("media_category") String mediaCategory) {
    }

    record InitializeResponse(InitializeData data) {
    }

    record InitializeData(
            String id,
            @JsonProperty("media_key") String mediaKey,
            @JsonProperty("expires_after_secs") Long expiresAfterSecs) {
    }

    record FinalizeResponse(InitializeData data, @JsonProperty("processing_info") ProcessingInfo processingInfo) {
    }

    record ProcessingInfo(
            String state,
            @JsonProperty("check_after_secs") Long checkAfterSecs,
            String error) {
    }

    record StatusResponse(@JsonProperty("processing_info") ProcessingInfo processingInfo) {
    }
}
