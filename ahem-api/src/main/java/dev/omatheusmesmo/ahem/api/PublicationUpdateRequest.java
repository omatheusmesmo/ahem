package dev.omatheusmesmo.ahem.api;

import java.time.OffsetDateTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PATCH /api/v1/publications/{id}}. Any non-null field replaces the current value
 * while the publication is {@code DRAFT} or {@code SCHEDULED}.
 */
public record PublicationUpdateRequest(
        OffsetDateTime scheduledAt,
        Boolean aiGenerated,
        Boolean madeForKids,
        @Size(max = PublicationCreateRequest.MAX_ITEMS, message = "must have at most {max} entries") List<@Valid PublicationItemRequest> items) {

    public PublicationUpdateRequest(
            OffsetDateTime scheduledAt,
            Boolean aiGenerated,
            List<PublicationItemRequest> items) {
        this(scheduledAt, aiGenerated, null, items);
    }
}
