package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaBucket;

public interface YouTubeQuotaRepository {

    void recordUsage(UUID accountId, LocalDate quotaDate, YouTubeQuotaBucket bucket, int units, Instant now);

    /** What the channel of the account used, counting every user who connected it. */
    int usageForAcrossOwners(UUID accountId, LocalDate quotaDate, YouTubeQuotaBucket bucket);
}
