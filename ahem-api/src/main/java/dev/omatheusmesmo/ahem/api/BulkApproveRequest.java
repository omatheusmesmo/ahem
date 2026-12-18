package dev.omatheusmesmo.ahem.api;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Body of {@code POST /api/v1/publications/approve}. Either {@code ids} or {@code series} (with
 * optional {@code from}/{@code to}) must be given.
 */
public record BulkApproveRequest(
        List<UUID> ids,
        String series,
        OffsetDateTime from,
        OffsetDateTime to,
        Boolean force) {
}
