package dev.omatheusmesmo.ahem.api;

import java.util.UUID;

/**
 * Something about a composition, with severity {@code ERROR}, {@code WARNING} or {@code INFO}. The
 * numbers are absent when the problem is not a count.
 */
public record CompositionFindingResponse(
        String severity,
        UUID accountId,
        String field,
        Long limit,
        Long found,
        Long excess,
        String message) {
}
