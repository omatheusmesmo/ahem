package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.util.List;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.Encoded;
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

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;

@RegisterRestClient(configKey = "linkedin-api")
@RegisterProvider(OutboundRequestLoggingFilter.class)
@Path("/rest")
public interface LinkedInVideosApiClient {

    @POST
    @Path("/videos")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    InitializeVideoUploadResponse initializeUpload(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("LinkedIn-Version") String linkedInVersion,
            @HeaderParam("X-Restli-Protocol-Version") String restliProtocolVersion,
            @QueryParam("action") String action,
            InitializeVideoUploadRequest body);

    @POST
    @Path("/videos")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    void finalizeUpload(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("LinkedIn-Version") String linkedInVersion,
            @HeaderParam("X-Restli-Protocol-Version") String restliProtocolVersion,
            @QueryParam("action") String action,
            FinalizeVideoUploadRequest body);

    @GET
    @Path("/videos/{encodedUrn}")
    @Produces(MediaType.APPLICATION_JSON)
    VideoStatusResponse getVideo(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("LinkedIn-Version") String linkedInVersion,
            @HeaderParam("X-Restli-Protocol-Version") String restliProtocolVersion,
            @Encoded @PathParam("encodedUrn") String encodedUrn);

    record InitializeVideoUploadRequest(InitializeVideoUploadInner initializeUploadRequest) {
    }

    record InitializeVideoUploadInner(
            String owner,
            long fileSizeBytes,
            boolean uploadCaptions,
            boolean uploadThumbnail) {
    }

    record InitializeVideoUploadResponse(InitializeVideoUploadValue value) {
    }

    record InitializeVideoUploadValue(
            String video,
            String uploadToken,
            List<UploadInstruction> uploadInstructions) {
    }

    record UploadInstruction(
            String uploadUrl,
            long firstByte,
            long lastByte) {
    }

    record FinalizeVideoUploadRequest(FinalizeVideoUploadInner finalizeUploadRequest) {
    }

    record FinalizeVideoUploadInner(String video, String uploadToken, List<String> uploadedPartIds) {
    }

    record VideoStatusResponse(String status, String processingFailureReason) {
    }
}
