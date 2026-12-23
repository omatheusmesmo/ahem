package dev.omatheusmesmo.ahem.api;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Aggregated metrics for one published publication at the series main checkpoint.
 * Every {@code *Per1000} field is an Ahem-computed value rather than a native platform metric.
 */
public record SeriesMetricRowResponse(
        UUID publicationId,
        Integer postOrdinal,
        String post,
        String network,
        String format,
        String postedAtLocal,
        String linkedinFormat,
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
        BigDecimal savesPer1000,
        BigDecimal likesPer1000,
        BigDecimal commentsPer1000,
        BigDecimal repostsPer1000,
        BigDecimal profileVisitsPer1000,
        BigDecimal followsPer1000,
        BigDecimal linkClicksPer1000,
        String notes) {
}
