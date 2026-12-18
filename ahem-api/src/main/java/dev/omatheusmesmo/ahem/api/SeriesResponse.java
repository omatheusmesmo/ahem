package dev.omatheusmesmo.ahem.api;

import java.util.UUID;

/**
 * Response representation of a content series.
 */
public record SeriesResponse(
        UUID id,
        String slug,
        String title,
        String timezone) {
}
