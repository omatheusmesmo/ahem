package dev.omatheusmesmo.ahem.adapter.in.nativeimage;

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.ContainerStatusResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.MediaContainerResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.MediaDetailsResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitConfig;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitEntry;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.RecentMedia;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.RecentMediaResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphOAuthClient.LongLivedTokenResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphOAuthClient.MeResponse;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthApiClient.ShortLivedTokenEntry;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthApiClient.ShortLivedTokenResponse;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection(targets = {
        ShortLivedTokenResponse.class,
        ShortLivedTokenEntry.class,
        LongLivedTokenResponse.class,
        MeResponse.class,
        PublishingLimitResponse.class,
        PublishingLimitEntry.class,
        PublishingLimitConfig.class,
        MediaContainerResponse.class,
        ContainerStatusResponse.class,
        RecentMediaResponse.class,
        RecentMedia.class,
        MediaDetailsResponse.class
})
final class InstagramApiReflection {

    private InstagramApiReflection() {
    }
}
