package dev.omatheusmesmo.ahem.api;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/publications/{id}/schedule}. Accepts either an offset timestamp or
 * a local date-time together with an optional IANA time zone (defaulting to the series time zone or
 * UTC when standalone).
 */
public record PublicationScheduleRequest(
        OffsetDateTime scheduledAt,
        LocalDateTime localDateTime,
        @Size(max = 64, message = "must have at most {max} characters") String zone) {
}
