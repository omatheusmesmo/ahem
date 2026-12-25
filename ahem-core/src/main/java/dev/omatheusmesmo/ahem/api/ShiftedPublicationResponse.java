package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

public record ShiftedPublicationResponse(
        UUID id,
        UUID accountId,
        String network,
        String status,
        String statusAfter,
        Instant scheduledAt,
        Instant newScheduledAt,
        Boolean madeForKids) {
}
