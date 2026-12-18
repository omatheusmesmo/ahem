package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.util.List;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Versioned Instagram Graph calls shared with publishing (#24, #25) and insights (#30).
 */
@RegisterRestClient(configKey = "instagram-graph")
public interface InstagramGraphApiClient {

    @GET
    @Path("/{version}/{igUserId}/content_publishing_limit")
    @Produces(MediaType.APPLICATION_JSON)
    PublishingLimitResponse contentPublishingLimit(
            @PathParam("version") String version,
            @PathParam("igUserId") String igUserId,
            @QueryParam("fields") String fields,
            @QueryParam("access_token") String accessToken);

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PublishingLimitResponse(List<PublishingLimitEntry> data) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PublishingLimitEntry(
            @JsonProperty("quota_usage") Integer quotaUsage,
            PublishingLimitConfig config) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PublishingLimitConfig(
            @JsonProperty("quota_total") Integer quotaTotal,
            @JsonProperty("quota_duration") Integer quotaDuration) {
    }
}
