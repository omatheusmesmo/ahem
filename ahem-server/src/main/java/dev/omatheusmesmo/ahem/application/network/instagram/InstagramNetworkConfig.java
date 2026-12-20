package dev.omatheusmesmo.ahem.application.network.instagram;

import java.time.Duration;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.networks.instagram")
public interface InstagramNetworkConfig {

    @WithDefault("v27.0")
    String apiVersion();

    @WithDefault("instagram_business_basic,instagram_business_content_publish,instagram_business_manage_insights")
    String scopes();

    @WithDefault("true")
    boolean shareToFeed();

    @WithDefault("0")
    long reelThumbOffsetMs();

    @WithDefault("1m")
    Duration reelPollInterval();
}
