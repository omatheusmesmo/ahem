package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.util.List;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.annotation.RegisterProvider;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;
import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import io.hyperfoil.tools.jjq.mapper.JqInclude;
import io.hyperfoil.tools.jjq.mapper.JqMapped;

@RegisterRestClient(configKey = "linkedin-api")
@RegisterProvider(OutboundRequestLoggingFilter.class)
@Path("/rest")
public interface LinkedInPostsApiClient {

    @POST
    @Path("/posts")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    RestResponse<Void> createPost(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("LinkedIn-Version") String linkedInVersion,
            @HeaderParam("X-Restli-Protocol-Version") String restliProtocolVersion,
            CreatePostRequest body);

    @JqMapped
    @JqInclude(JqInclude.Include.NON_NULL)
    record CreatePostRequest(
            String author,
            String commentary,
            String visibility,
            Distribution distribution,
            String lifecycleState,
            boolean isReshareDisabledByAuthor,
            Content content) {
    }

    @JqMapped
    record Distribution(
            String feedDistribution,
            List<String> targetEntities,
            List<String> thirdPartyDistributionChannels) {
    }

    @JqMapped
    @JqInclude(JqInclude.Include.NON_NULL)
    record Content(MediaContent media, MultiImageContent multiImage) {

        Content(MediaContent media) {
            this(media, null);
        }
    }

    @JqMapped
    @JqInclude(JqInclude.Include.NON_NULL)
    record MediaContent(String title, String id, String altText) {

        MediaContent(String title, String id) {
            this(title, id, null);
        }
    }

    @JqMapped
    record MultiImageContent(List<ImageContent> images) {
    }

    @JqMapped
    @JqInclude(JqInclude.Include.NON_NULL)
    record ImageContent(String id, String altText) {
    }
}
