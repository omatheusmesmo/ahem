package dev.omatheusmesmo.ahem.api;

import java.util.List;

/**
 * Series metrics summary at the main checkpoint. Derived per-1,000 values are explicitly disclosed
 * as Ahem-computed fields.
 */
public record SeriesMetricsResponse(
        String series,
        String timezone,
        int checkpointHours,
        String derivedMetricsDisclosure,
        List<SeriesMetricRowResponse> rows) {
}
