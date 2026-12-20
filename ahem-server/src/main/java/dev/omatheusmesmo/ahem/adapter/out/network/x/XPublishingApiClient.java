package dev.omatheusmesmo.ahem.adapter.out.network.x;

import java.util.List;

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

import dev.omatheusmesmo.ahem.adapter.out.network.OutboundRequestLoggingFilter;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;

@RegisterRestClient(configKey = "x-api")
@RegisterProvider(OutboundRequestLoggingFilter.class)
@Path("/2")
public interface XPublishingApiClient {

    @POST
    @Path("/tweets")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    CreateTweetResponse createTweet(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("Idempotency-Key") String idempotencyKey,
            CreateTweetRequest body);

    @GET
    @Path("/users/{userId}/tweets")
    @Produces(MediaType.APPLICATION_JSON)
    UserTweetsResponse listUserTweets(
            @HeaderParam("Authorization") String authorization,
            @PathParam("userId") String userId,
            @QueryParam("max_results") int maxResults,
            @QueryParam("tweet.fields") String tweetFields);

    @JqMapped
    record CreateTweetRequest(
            String text,
            MediaPayload media,
            ReplyPayload reply,
            @JqName("made_with_ai") Boolean madeWithAi) {
    }

    @JqMapped
    record MediaPayload(@JqName("media_ids") List<String> mediaIds) {
    }

    @JqMapped
    record ReplyPayload(@JqName("in_reply_to_tweet_id") String inReplyToTweetId) {
    }

    record CreateTweetResponse(TweetData data) {
    }

    @JqMapped
    record TweetData(
            String id,
            String text,
            @JqName("referenced_tweets") List<ReferencedTweet> referencedTweets) {
    }

    record ReferencedTweet(String type, String id) {
    }

    record UserTweetsResponse(List<TweetData> data) {
    }
}
