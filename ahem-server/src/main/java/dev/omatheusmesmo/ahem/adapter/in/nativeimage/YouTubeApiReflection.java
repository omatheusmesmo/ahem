package dev.omatheusmesmo.ahem.adapter.in.nativeimage;

import dev.omatheusmesmo.ahem.adapter.out.network.youtube.GoogleOAuthApiClient.TokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.ChannelItem;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.ChannelSnippet;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.ChannelsResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.InsertVideoRequest;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.PaidProductPlacementDetails;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.ProcessingDetails;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideoItem;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideoItemStatus;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideoSnippet;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideoStatistics;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideoStatus;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeApiClient.VideosListResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeUploadSession;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection(targets = {
        TokenResponse.class,
        ChannelsResponse.class,
        ChannelItem.class,
        ChannelSnippet.class,
        InsertVideoRequest.class,
        VideoSnippet.class,
        VideoStatus.class,
        PaidProductPlacementDetails.class,
        VideosListResponse.class,
        VideoItem.class,
        VideoItemStatus.class,
        ProcessingDetails.class,
        VideoStatistics.class,
        YouTubeUploadSession.class
})
final class YouTubeApiReflection {

    private YouTubeApiReflection() {
    }
}
