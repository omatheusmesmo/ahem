package dev.omatheusmesmo.ahem.api;

import java.util.List;

/**
 * Comparison of per-1,000 metrics across groups. When {@code unequalGroupSizes} is {@code true},
 * the result should be read as directional only.
 */
public record MetricsComparisonResponse(
        String series,
        String groupBy,
        int checkpointHours,
        boolean unequalGroupSizes,
        String interpretationNote,
        String derivedMetricsDisclosure,
        List<MetricsComparisonGroupResponse> groups) {
}
