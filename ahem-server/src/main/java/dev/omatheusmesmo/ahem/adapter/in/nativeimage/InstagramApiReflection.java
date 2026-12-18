package dev.omatheusmesmo.ahem.adapter.in.nativeimage;

import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitConfig;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitEntry;
import dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramGraphApiClient.PublishingLimitResponse;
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
        PublishingLimitConfig.class
})
final class InstagramApiReflection {

    private InstagramApiReflection() {
    }
}
