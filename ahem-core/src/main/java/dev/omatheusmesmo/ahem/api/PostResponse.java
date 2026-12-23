package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Response representation of a post inside a series.
 */
public record PostResponse(
        UUID id,
        UUID seriesId,
        int ordinal,
        String slug,
        String title,
        LocalDate plannedDate) {
}
