package dev.omatheusmesmo.ahem.api;

import java.util.List;

/**
 * Body of {@code POST /api/v1/posts/{id}/composition/preview}: what applying would produce.
 */
public record CompositionPreviewResponse(
        List<CompositionPlannedResponse> publications,
        List<CompositionFindingResponse> findings) {
}
