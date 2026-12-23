package dev.omatheusmesmo.ahem.api;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record ManualMetricsRequest(
        @Min(value = 0, message = "must be {value} or more") Integer hoursAfterPublish,
        @Min(value = 0, message = "must be {value} or more") Long impressions,
        @Min(value = 0, message = "must be {value} or more") Long likes,
        @Min(value = 0, message = "must be {value} or more") Long comments,
        @Min(value = 0, message = "must be {value} or more") Long reposts,
        @Min(value = 0, message = "must be {value} or more") Long saves,
        @Min(value = 0, message = "must be {value} or more") Long profileVisits,
        @Min(value = 0, message = "must be {value} or more") Long follows,
        @Min(value = 0, message = "must be {value} or more") Long linkClicks,
        @Min(value = 0, message = "must be {value} or more") Long videoViews,
        @DecimalMin(value = "0", message = "must be {value} or more") BigDecimal avgWatchSeconds,
        @Size(max = 2000, message = "must have at most {max} characters") String note) {
}
