package dev.omatheusmesmo.ahem.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Something about a composition the owner should know. {@code accountId} is {@code null} when it is not
 * about one target, and the numbers are {@code null} when the problem is not a count.
 */
public record CompositionFinding(FindingSeverity severity, UUID accountId, String field, Long limit, Long found,
        Long excess, String message) {

    public CompositionFinding {
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(message, "message");
    }

    public static CompositionFinding error(UUID accountId, String field, String message) {
        return new CompositionFinding(FindingSeverity.ERROR, accountId, field, null, null, null, message);
    }

    public static CompositionFinding warning(UUID accountId, String field, String message) {
        return new CompositionFinding(FindingSeverity.WARNING, accountId, field, null, null, null, message);
    }

    public static CompositionFinding info(UUID accountId, String field, String message) {
        return new CompositionFinding(FindingSeverity.INFO, accountId, field, null, null, null, message);
    }

    public static CompositionFinding over(UUID accountId, String field, long limit, long found, String message) {
        return new CompositionFinding(FindingSeverity.ERROR, accountId, field, limit, found, found - limit, message);
    }
}
