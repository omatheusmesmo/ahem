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

    @GET
    @Path("/tweets")
    @Produces(MediaType.APPLICATION_JSON)
    TweetsLookupResponse lookupTweets(
            @HeaderParam("Authorization") String authorization,
            @QueryParam("ids") String ids,
            @QueryParam("tweet.fields") String tweetFields,
            @QueryParam("expansions") String expansions,
            @QueryParam("media.fields") String mediaFields);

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
            @JqName("referenced_tweets") List<ReferencedTweet> referencedTweets,
            @JqName("note_tweet") NoteTweet noteTweet) {

        /** The whole text: X shortens {@code text} for a long post and gives the rest in {@code note_tweet}. */
        String fullText() {
            return noteTweet == null || noteTweet.text() == null ? text : noteTweet.text();
        }
    }

    record NoteTweet(String text) {
    }

    record ReferencedTweet(String type, String id) {
    }

    record UserTweetsResponse(List<TweetData> data) {
    }

    @JqMapped
    record TweetsLookupResponse(
            List<TweetMetricsData> data,
            TweetIncludes includes,
            List<TweetLookupError> errors) {
    }

    @JqMapped
    record TweetMetricsData(
            String id,
            @JqName("public_metrics") TweetPublicMetrics publicMetrics,
            @JqName("non_public_metrics") TweetPrivateMetrics nonPublicMetrics,
            @JqName("organic_metrics") TweetPrivateMetrics organicMetrics,
            TweetAttachments attachments) {
    }

    @JqMapped
    record TweetPublicMetrics(
            @JqName("impression_count") Long impressionCount,
            @JqName("like_count") Long likeCount,
            @JqName("reply_count") Long replyCount,
            @JqName("retweet_count") Long retweetCount,
            @JqName("quote_count") Long quoteCount,
            @JqName("bookmark_count") Long bookmarkCount) {
    }

    @JqMapped
    record TweetPrivateMetrics(
            @JqName("impression_count") Long impressionCount,
            @JqName("like_count") Long likeCount,
            @JqName("reply_count") Long replyCount,
            @JqName("retweet_count") Long retweetCount,
            @JqName("url_link_clicks") Long urlLinkClicks,
            @JqName("user_profile_clicks") Long userProfileClicks) {
    }

    @JqMapped
    record TweetAttachments(@JqName("media_keys") List<String> mediaKeys) {
    }

    @JqMapped
    record TweetIncludes(List<MediaMetricsData> media) {
    }

    @JqMapped
    record MediaMetricsData(
            @JqName("media_key") String mediaKey,
            String type,
            @JqName("public_metrics") MediaViewMetrics publicMetrics,
            @JqName("organic_metrics") MediaViewMetrics organicMetrics) {
    }

    @JqMapped
    record MediaViewMetrics(@JqName("view_count") Long viewCount) {
    }

    @JqMapped
    record TweetLookupError(String title, String detail, String type) {
    }
}
