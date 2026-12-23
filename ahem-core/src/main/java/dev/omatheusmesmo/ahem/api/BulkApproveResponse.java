package dev.omatheusmesmo.ahem.api;

import java.util.List;
import java.util.UUID;

/**
 * Response of {@code POST /api/v1/publications/approve}.
 */
public record BulkApproveResponse(
        List<UUID> approvedIds,
        int count) {
}
