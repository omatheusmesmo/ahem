package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.util.List;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.hyperfoil.tools.jjq.value.JqValue;

/**
 * Versioned Instagram Graph calls shared with publishing (#24, #25) and insights (#30).
 */
@RegisterRestClient(configKey = "instagram-graph")
@RegisterProvider(OutboundRequestLoggingFilter.class)
public interface InstagramGraphApiClient {

    @GET
    @Path("/{version}/{igUserId}/content_publishing_limit")
    @Produces(MediaType.APPLICATION_JSON)
    PublishingLimitResponse contentPublishingLimit(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @QueryParam("fields") String fields,
            @QueryParam("access_token") String accessToken);

    @POST
    @Path("/{version}/{igUserId}/media")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    MediaContainerResponse createCarouselChild(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @FormParam("image_url") String imageUrl,
            @FormParam("is_carousel_item") boolean carouselItem,
            @FormParam("access_token") String accessToken);

    @POST
    @Path("/{version}/{igUserId}/media")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    MediaContainerResponse createAiCarouselChild(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @FormParam("image_url") String imageUrl,
            @FormParam("is_carousel_item") boolean carouselItem,
            @FormParam("is_ai_generated") boolean aiGenerated,
            @FormParam("access_token") String accessToken);

    @POST
    @Path("/{version}/{igUserId}/media")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    MediaContainerResponse createSingleImage(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @FormParam("image_url") String imageUrl,
            @FormParam("caption") String caption,
            @FormParam("access_token") String accessToken);

    @POST
    @Path("/{version}/{igUserId}/media")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    MediaContainerResponse createAiSingleImage(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @FormParam("image_url") String imageUrl,
            @FormParam("caption") String caption,
            @FormParam("is_ai_generated") boolean aiGenerated,
            @FormParam("access_token") String accessToken);

    /**
     * A single image post container. A {@code null} {@code altText} or {@code aiGenerated} leaves the
     * field out of the form.
     */
    @POST
    @Path("/{version}/{igUserId}/media")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    MediaContainerResponse createImagePost(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @FormParam("image_url") String imageUrl,
            @FormParam("caption") String caption,
            @FormParam("alt_text") String altText,
            @FormParam("is_ai_generated") Boolean aiGenerated,
            @FormParam("access_token") String accessToken);

    @POST
    @Path("/{version}/{igUserId}/media")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    MediaContainerResponse createReel(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @FormParam("media_type") String mediaType,
            @FormParam("video_url") String videoUrl,
            @FormParam("caption") String caption,
            @FormParam("share_to_feed") boolean shareToFeed,
            @FormParam("cover_url") String coverUrl,
            @FormParam("thumb_offset") Long thumbOffset,
            @FormParam("access_token") String accessToken);

    @POST
    @Path("/{version}/{igUserId}/media")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    MediaContainerResponse createAiReel(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @FormParam("media_type") String mediaType,
            @FormParam("video_url") String videoUrl,
            @FormParam("caption") String caption,
            @FormParam("share_to_feed") boolean shareToFeed,
            @FormParam("cover_url") String coverUrl,
            @FormParam("thumb_offset") Long thumbOffset,
            @FormParam("is_ai_generated") boolean aiGenerated,
            @FormParam("access_token") String accessToken);

    @POST
    @Path("/{version}/{igUserId}/media")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    MediaContainerResponse createCarousel(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @FormParam("media_type") String mediaType,
            @FormParam("children") String children,
            @FormParam("caption") String caption,
            @FormParam("access_token") String accessToken);

    @POST
    @Path("/{version}/{igUserId}/media")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    MediaContainerResponse createAiCarousel(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @FormParam("media_type") String mediaType,
            @FormParam("children") String children,
            @FormParam("caption") String caption,
            @FormParam("is_ai_generated") boolean aiGenerated,
            @FormParam("access_token") String accessToken);

    @GET
    @Path("/{version}/{containerId}")
    @Produces(MediaType.APPLICATION_JSON)
    ContainerStatusResponse containerStatus(
            @PathParam("version") String version,
            @PathParam("containerId") String containerId,
            @QueryParam("fields") String fields,
            @QueryParam("access_token") String accessToken);

    @POST
    @Path("/{version}/{igUserId}/media_publish")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON)
    MediaContainerResponse publishMedia(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @FormParam("creation_id") String creationId,
            @FormParam("access_token") String accessToken);

    @GET
    @Path("/{version}/{igUserId}/media")
    @Produces(MediaType.APPLICATION_JSON)
    RecentMediaResponse recentMedia(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @QueryParam("fields") String fields,
            @QueryParam("limit") int limit,
            @QueryParam("access_token") String accessToken);

    @GET
    @Path("/{version}/{mediaId}")
    @Produces(MediaType.APPLICATION_JSON)
    MediaDetailsResponse mediaDetails(
            @PathParam("version") String version,
            @PathParam("mediaId") String mediaId,
            @QueryParam("fields") String fields,
            @QueryParam("access_token") String accessToken);

    @GET
    @Path("/{version}/{mediaId}/insights")
    @Produces(MediaType.APPLICATION_JSON)
    InsightsResponse insights(
            @PathParam("version") String version,
            @PathParam("mediaId") String mediaId,
            @QueryParam("metric") String metric,
            @QueryParam("access_token") String accessToken);

    @JqMapped
    record PublishingLimitResponse(List<PublishingLimitEntry> data) {
    }

    @JqMapped
    record PublishingLimitEntry(
            @JqName("quota_usage") Integer quotaUsage,
            PublishingLimitConfig config) {
    }

    @JqMapped
    record PublishingLimitConfig(
            @JqName("quota_total") Integer quotaTotal,
            @JqName("quota_duration") Integer quotaDuration) {
    }

    @JqMapped
    record MediaContainerResponse(String id) {
    }

    @JqMapped
    record ContainerStatusResponse(@JqName("status_code") String statusCode, String status) {
    }

    @JqMapped
    record RecentMediaResponse(List<RecentMedia> data) {
    }

    @JqMapped
    record RecentMedia(String id, String caption, String timestamp) {
    }

    @JqMapped
    record MediaDetailsResponse(String id, String permalink) {
    }

    @JqMapped
    record InsightsResponse(List<InsightEntry> data) {
    }

    @JqMapped
    record InsightEntry(
            String name,
            List<InsightValue> values,
            @JqName("total_value") InsightValue totalValue) {

        public JqValue resolvedValue() {
            if (totalValue != null && totalValue.value() != null && !totalValue.value().isNull()) {
                return totalValue.value();
            }
            if (values != null) {
                for (InsightValue entry : values) {
                    if (entry != null && entry.value() != null && !entry.value().isNull()) {
                        return entry.value();
                    }
                }
            }
            return null;
        }
    }

    @JqMapped
    record InsightValue(JqValue value) {
    }
}
