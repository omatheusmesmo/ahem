package dev.omatheusmesmo.ahem.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record MetricSnapshotResponse(
        UUID id,
        UUID publicationId,
        Instant capturedAt,
        Integer hoursAfterPublish,
        Long impressions,
        Long likes,
        Long comments,
        Long reposts,
        Long saves,
        Long profileVisits,
        Long follows,
        Long linkClicks,
        Long videoViews,
        BigDecimal avgWatchSeconds,
        String source,
        String note) {
}
