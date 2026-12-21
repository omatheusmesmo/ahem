package dev.omatheusmesmo.ahem.api;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/publications/approve}. Either {@code ids} or {@code series} (with
 * optional {@code from}/{@code to}) must be given.
 */
public record BulkApproveRequest(
        @Size(max = 500) List<UUID> ids,
        @Size(max = 255) String series,
        OffsetDateTime from,
        OffsetDateTime to,
        Boolean force) {
}
