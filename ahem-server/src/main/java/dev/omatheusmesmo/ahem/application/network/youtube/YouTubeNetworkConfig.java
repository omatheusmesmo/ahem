package dev.omatheusmesmo.ahem.application.network.youtube;

import java.time.Duration;
import java.util.Optional;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.networks.youtube")
public interface YouTubeNetworkConfig {

    @WithDefault("28")
    String categoryId();

    Optional<String> defaultLanguage();

    @WithDefault("false")
    boolean uploadAhead();

    @WithDefault("5")
    int dailyCap();

    @WithDefault("https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.readonly")
    String scopes();

    @WithDefault("false")
    boolean analyticsEnabled();

    @WithDefault("8388608")
    long chunkSizeBytes();

    @WithDefault("10s")
    Duration processingPollInterval();

    QuotaConfig quota();

    interface QuotaConfig {

        @WithDefault("100")
        int dailyUploadLimit();

        @WithDefault("10000")
        int dailyGeneralLimit();

        @WithDefault("1")
        int videosInsertCost();

        @WithDefault("50")
        int thumbnailsSetCost();

        @WithDefault("1")
        int videosListCost();

        @WithDefault("1")
        int channelsListCost();
    }
}
