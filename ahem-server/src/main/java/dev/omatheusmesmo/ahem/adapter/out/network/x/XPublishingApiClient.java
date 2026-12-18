package dev.omatheusmesmo.ahem.adapter.out.network.x;

import java.util.List;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import com.fasterxml.jackson.annotation.JsonProperty;

@RegisterRestClient(configKey = "x-api")
@jakarta.ws.rs.Path("/2")
public interface XPublishingApiClient {

    @POST
    @jakarta.ws.rs.Path("/tweets")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    CreateTweetResponse createTweet(
            @HeaderParam("Authorization") String authorization,
            @HeaderParam("Idempotency-Key") String idempotencyKey,
            CreateTweetRequest body);

    @GET
    @jakarta.ws.rs.Path("/users/{userId}/tweets")
    @Produces(MediaType.APPLICATION_JSON)
    UserTweetsResponse listUserTweets(
            @HeaderParam("Authorization") String authorization,
            @PathParam("userId") String userId,
            @QueryParam("max_results") int maxResults,
            @QueryParam("tweet.fields") String tweetFields);

    record CreateTweetRequest(
            String text,
            MediaPayload media,
            ReplyPayload reply,
            @JsonProperty("made_with_ai") Boolean madeWithAi) {
    }

    record MediaPayload(@JsonProperty("media_ids") List<String> mediaIds) {
    }

    record ReplyPayload(@JsonProperty("in_reply_to_tweet_id") String inReplyToTweetId) {
    }

    record CreateTweetResponse(TweetData data) {
    }

    record TweetData(
            String id,
            String text,
            @JsonProperty("referenced_tweets") List<ReferencedTweet> referencedTweets) {
    }

    record ReferencedTweet(String type, String id) {
    }

    record UserTweetsResponse(List<TweetData> data) {
    }
}
