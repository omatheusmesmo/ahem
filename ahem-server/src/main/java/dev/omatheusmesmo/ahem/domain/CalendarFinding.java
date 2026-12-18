package dev.omatheusmesmo.ahem.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record CalendarFinding(
        CalendarRule rule,
        FindingSeverity severity,
        LocalDate date,
        List<UUID> publicationIds,
        String message) {

    public CalendarFinding {
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(message, "message");
        publicationIds = publicationIds == null ? List.of() : List.copyOf(publicationIds);
    }
}
