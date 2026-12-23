package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AgendaPublicationResponse(
        UUID id,
        UUID postId,
        String postTitle,
        String localTime,
        Instant scheduledAt,
        String network,
        String format,
        String status,
        String permalink,
        List<ManualTaskResponse> tasks) {
}
