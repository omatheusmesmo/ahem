package dev.omatheusmesmo.ahem.api;

import java.util.List;
import java.util.UUID;

/**
 * Response representation of a content series.
 */
public record SeriesResponse(
        UUID id,
        String slug,
        String title,
        String timezone,
        List<String> quietWeekdays) {

    public SeriesResponse {
        quietWeekdays = quietWeekdays == null ? List.of() : quietWeekdays;
    }
}
