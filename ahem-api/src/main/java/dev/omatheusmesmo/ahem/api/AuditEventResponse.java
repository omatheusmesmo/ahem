package dev.omatheusmesmo.ahem.api;

import java.time.Instant;
import java.util.UUID;

/**
 * An entry in the security audit log returned by {@code GET /api/v1/admin/audit}.
 */
public record AuditEventResponse(
        UUID id,
        Instant at,
        String actor,
        String actorType,
        String action,
        String target,
        String outcome,
        String clientAddress,
        UUID actorUserId) {
}
