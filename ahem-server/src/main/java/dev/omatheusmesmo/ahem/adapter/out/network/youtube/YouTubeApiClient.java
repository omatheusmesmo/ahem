package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import java.io.File;
import java.util.List;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.RestResponse;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

@RegisterRestClient(configKey = "youtube-api")
public interface YouTubeApiClient {

    @GET
    @Path("/youtube/v3/channels")
    @Produces(MediaType.APPLICATION_JSON)
    ChannelsResponse channels(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("part") String part,
            @QueryParam("mine") boolean mine);

    @POST
    @Path("/upload/youtube/v3/videos")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    RestResponse<Void> initializeResumableUpload(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("uploadType") String uploadType,
            @QueryParam("part") String part,
            @HeaderParam("X-Upload-Content-Length") long contentLength,
            @HeaderParam("X-Upload-Content-Type") String contentType,
            InsertVideoRequest body);

    @POST
    @Path("/upload/youtube/v3/thumbnails/set")
    @Produces(MediaType.APPLICATION_JSON)
    RestResponse<String> setThumbnail(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("videoId") String videoId,
            @HeaderParam("Content-Type") String contentType,
            @HeaderParam("Content-Length") long contentLength,
            File body);

    @GET
    @Path("/youtube/v3/videos")
    @Produces(MediaType.APPLICATION_JSON)
    VideosListResponse videos(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("part") String part,
            @QueryParam("id") String id);

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChannelsResponse(List<ChannelItem> items) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChannelItem(String id, ChannelSnippet snippet) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ChannelSnippet(String title, String customUrl) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record InsertVideoRequest(
            VideoSnippet snippet,
            VideoStatus status,
            PaidProductPlacementDetails paidProductPlacementDetails) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record VideoSnippet(
            String title,
            String description,
            String categoryId,
            List<String> tags,
            String defaultLanguage) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record VideoStatus(
            String privacyStatus,
            String publishAt,
            Boolean selfDeclaredMadeForKids,
            Boolean containsSyntheticMedia) {
    }

    record PaidProductPlacementDetails(boolean hasPaidProductPlacement) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record VideosListResponse(List<VideoItem> items) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record VideoItem(
            String id,
            VideoItemStatus status,
            ProcessingDetails processingDetails) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record VideoItemStatus(
            String uploadStatus,
            String failureReason,
            String rejectionReason,
            String privacyStatus,
            String publishAt,
            Boolean selfDeclaredMadeForKids) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ProcessingDetails(String processingStatus, String processingFailureReason) {
    }
}
