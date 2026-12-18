package dev.omatheusmesmo.ahem.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record CalendarFindingResponse(
        String rule,
        String severity,
        LocalDate date,
        List<UUID> publicationIds,
        String message) {
}
