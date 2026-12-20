package dev.omatheusmesmo.ahem.api;

import java.time.OffsetDateTime;
import java.util.List;

import jakarta.validation.Valid;

/**
 * Body of {@code PATCH /api/v1/publications/{id}}. Any non-null field replaces the current value
 * while the publication is {@code DRAFT} or {@code SCHEDULED}.
 */
public record PublicationUpdateRequest(
        OffsetDateTime scheduledAt,
        Boolean aiGenerated,
        Boolean madeForKids,
        List<@Valid PublicationItemRequest> items) {

    public PublicationUpdateRequest(
            OffsetDateTime scheduledAt,
            Boolean aiGenerated,
            List<PublicationItemRequest> items) {
        this(scheduledAt, aiGenerated, null, items);
    }
}
