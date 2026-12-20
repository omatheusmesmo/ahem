package dev.omatheusmesmo.ahem.api;

import java.math.BigDecimal;

/**
 * Per-group average rates per 1,000 impressions. All averages are Ahem-computed values rather than
 * native platform metrics.
 */
public record MetricsComparisonGroupResponse(
        String group,
        int count,
        BigDecimal avgSavesPer1000,
        BigDecimal avgLikesPer1000,
        BigDecimal avgCommentsPer1000,
        BigDecimal avgRepostsPer1000,
        BigDecimal avgProfileVisitsPer1000,
        BigDecimal avgFollowsPer1000,
        BigDecimal avgLinkClicksPer1000) {
}
