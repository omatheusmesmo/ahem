package dev.omatheusmesmo.ahem.api;

import java.util.List;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PATCH /api/v1/series/{slug}}. The list replaces the current quiet weekdays, and an
 * empty one removes them.
 */
public record SeriesUpdateRequest(
        @NotNull(message = "is required") @Size(max = 7, message = "must have at most {max} entries") List<@NotNull(message = "is required") @Pattern(regexp = SeriesCreateRequest.WEEKDAY, message = SeriesCreateRequest.WEEKDAY_MESSAGE) String> quietWeekdays) {
}
