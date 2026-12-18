package dev.omatheusmesmo.ahem.api;

import java.util.List;

/**
 * Keyset-paginated slice of publications.
 */
public record PublicationPageResponse(
        List<PublicationResponse> items,
        String nextCursor) {
}
