package dev.omatheusmesmo.ahem.api;

import java.util.Set;
import java.util.UUID;

/**
 * The caller of {@code GET /api/v1/me}.
 *
 * @param roles effective roles of the credential used: its own roles limited by the role ceiling
 */
public record MeResponse(
        UUID id,
        String username,
        String displayName,
        String email,
        String instanceRole,
        String roleCeiling,
        Set<String> roles) {
}
