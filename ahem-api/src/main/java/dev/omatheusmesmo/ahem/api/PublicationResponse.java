package dev.omatheusmesmo.ahem.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Full publication representation returned by the REST API.
 */
public record PublicationResponse(
        UUID id,
        UUID postId,
        UUID accountId,
        String network,
        String format,
        String status,
        Instant scheduledAt,
        Instant approvedAt,
        Instant publishedAt,
        String externalId,
        String permalink,
        String failureReason,
        boolean aiGenerated,
        Boolean madeForKids,
        BigDecimal estimatedCostUsd,
        long version,
        Instant createdAt,
        Instant updatedAt,
        List<PublicationItemResponse> items,
        List<PublicationStepResponse> steps,
        List<String> allowedActions) {
}
