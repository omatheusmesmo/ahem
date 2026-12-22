package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record CompositionPlannedResponse(
        UUID accountId,
        String network,
        String format,
        Instant scheduledAt,
        Boolean madeForKids,
        List<CompositionPlannedItemResponse> items) {
}
