package dev.omatheusmesmo.ahem.api;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record ManualMetricsRequest(
        @Min(0) Integer hoursAfterPublish,
        @Min(0) Long impressions,
        @Min(0) Long likes,
        @Min(0) Long comments,
        @Min(0) Long reposts,
        @Min(0) Long saves,
        @Min(0) Long profileVisits,
        @Min(0) Long follows,
        @Min(0) Long linkClicks,
        @Min(0) Long videoViews,
        @DecimalMin("0") BigDecimal avgWatchSeconds,
        @Size(max = 2000) String note) {
}
