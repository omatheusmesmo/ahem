package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import java.time.Clock;
import java.time.LocalDate;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeNetworkConfig;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaBucket;
import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaClock;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.application.port.AccountHealthEnricher;
import dev.omatheusmesmo.ahem.application.port.YouTubeQuotaRepository;
import dev.omatheusmesmo.ahem.domain.Network;

@ApplicationScoped
public class YouTubeAccountHealthEnricher implements AccountHealthEnricher {

    private final YouTubeQuotaRepository quota;
    private final YouTubeNetworkConfig youtubeConfig;
    private final Clock clock;

    YouTubeAccountHealthEnricher(
            YouTubeQuotaRepository quota,
            YouTubeNetworkConfig youtubeConfig,
            Clock clock) {
        this.quota = quota;
        this.youtubeConfig = youtubeConfig;
        this.clock = clock;
    }

    @Override
    public Network network() {
        return Network.YOUTUBE;
    }

    @Override
    public AccountHealth enrich(AccountHealth health) {
        LocalDate today = YouTubeQuotaClock.quotaDate(clock.instant());
        int uploadsUsed = quota.usageForAcrossOwners(health.account().id(), today, YouTubeQuotaBucket.UPLOADS);
        int generalUsed = quota.usageForAcrossOwners(health.account().id(), today, YouTubeQuotaBucket.GENERAL);
        int uploadLimit = youtubeConfig.quota().dailyUploadLimit();
        int generalLimit = youtubeConfig.quota().dailyGeneralLimit();
        String hint = "General quota used today (Pacific Time): " + generalUsed + "/" + generalLimit
                + " units. Local daily upload cap: " + youtubeConfig.dailyCap()
                + ". Google may curtail or disable an API project after 90 consecutive days of inactivity.";
        return health.withPublishingQuota(uploadsUsed, uploadLimit, hint);
    }
}
