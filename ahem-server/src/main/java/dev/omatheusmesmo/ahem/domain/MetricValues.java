package dev.omatheusmesmo.ahem.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record MetricValues(
        Long impressions,
        Long likes,
        Long comments,
        Long reposts,
        Long saves,
        Long profileVisits,
        Long follows,
        Long linkClicks,
        Long videoViews,
        BigDecimal avgWatchSeconds) {

    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);
    private static final int RATE_SCALE = 2;

    public MetricValues {
        requireNonNegative(impressions, "impressions");
        requireNonNegative(likes, "likes");
        requireNonNegative(comments, "comments");
        requireNonNegative(reposts, "reposts");
        requireNonNegative(saves, "saves");
        requireNonNegative(profileVisits, "profileVisits");
        requireNonNegative(follows, "follows");
        requireNonNegative(linkClicks, "linkClicks");
        requireNonNegative(videoViews, "videoViews");
        if (avgWatchSeconds != null && avgWatchSeconds.signum() < 0) {
            throw new DomainException("avgWatchSeconds must not be negative");
        }
    }

    public static MetricValues empty() {
        return new MetricValues(null, null, null, null, null, null, null, null, null, null);
    }

    public MetricValues mergeWithOverride(MetricValues override) {
        if (override == null) {
            return this;
        }
        return new MetricValues(
                override.impressions != null ? override.impressions : impressions,
                override.likes != null ? override.likes : likes,
                override.comments != null ? override.comments : comments,
                override.reposts != null ? override.reposts : reposts,
                override.saves != null ? override.saves : saves,
                override.profileVisits != null ? override.profileVisits : profileVisits,
                override.follows != null ? override.follows : follows,
                override.linkClicks != null ? override.linkClicks : linkClicks,
                override.videoViews != null ? override.videoViews : videoViews,
                override.avgWatchSeconds != null ? override.avgWatchSeconds : avgWatchSeconds);
    }

    public BigDecimal savesPer1000() {
        return per1000(saves, impressions);
    }

    public BigDecimal likesPer1000() {
        return per1000(likes, impressions);
    }

    public BigDecimal commentsPer1000() {
        return per1000(comments, impressions);
    }

    public BigDecimal repostsPer1000() {
        return per1000(reposts, impressions);
    }

    public BigDecimal profileVisitsPer1000() {
        return per1000(profileVisits, impressions);
    }

    public BigDecimal followsPer1000() {
        return per1000(follows, impressions);
    }

    public BigDecimal linkClicksPer1000() {
        return per1000(linkClicks, impressions);
    }

    /**
     * Computes an Ahem-derived rate per 1,000 impressions with explicit {@code HALF_UP} rounding.
     * Returns {@code null} when either input is missing or {@code impressions} is zero.
     */
    public static BigDecimal per1000(Long value, Long impressions) {
        if (value == null || impressions == null || impressions <= 0L) {
            return null;
        }
        return BigDecimal.valueOf(value)
                .multiply(THOUSAND)
                .divide(BigDecimal.valueOf(impressions), RATE_SCALE, RoundingMode.HALF_UP);
    }

    private static void requireNonNegative(Long value, String field) {
        if (value != null && value < 0L) {
            throw new DomainException(field + " must not be negative");
        }
    }
}
