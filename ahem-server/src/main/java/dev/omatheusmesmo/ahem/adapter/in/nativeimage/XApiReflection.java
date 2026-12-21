package dev.omatheusmesmo.ahem.adapter.in.nativeimage;

import dev.omatheusmesmo.ahem.adapter.out.network.x.XMediaApiClient.FinalizeResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XMediaApiClient.InitializeData;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XMediaApiClient.InitializeRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XMediaApiClient.InitializeResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XMediaApiClient.ProcessingInfo;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XMediaApiClient.StatusResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthApiClient.TokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthApiClient.UserData;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthApiClient.UserMeResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.CreateTweetRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.CreateTweetResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.MediaMetricsData;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.MediaPayload;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.MediaViewMetrics;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.ReferencedTweet;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.ReplyPayload;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetAttachments;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetData;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetIncludes;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetLookupError;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetMetricsData;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetPrivateMetrics;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetPublicMetrics;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.TweetsLookupResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient.UserTweetsResponse;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection(targets = {
        TokenResponse.class,
        UserMeResponse.class,
        UserData.class,
        InitializeRequest.class,
        InitializeResponse.class,
        InitializeData.class,
        FinalizeResponse.class,
        ProcessingInfo.class,
        StatusResponse.class,
        CreateTweetRequest.class,
        CreateTweetResponse.class,
        MediaPayload.class,
        ReplyPayload.class,
        TweetData.class,
        ReferencedTweet.class,
        UserTweetsResponse.class,
        TweetsLookupResponse.class,
        TweetMetricsData.class,
        TweetPublicMetrics.class,
        TweetPrivateMetrics.class,
        TweetAttachments.class,
        TweetIncludes.class,
        MediaMetricsData.class,
        MediaViewMetrics.class,
        TweetLookupError.class
})
final class XApiReflection {
    private XApiReflection() {
    }
}
