package dev.omatheusmesmo.ahem.api;

import java.util.List;

public record CompositionApplyResponse(
        List<CompositionOutcomeResponse> created,
        List<CompositionOutcomeResponse> updated,
        List<CompositionOutcomeResponse> skipped,
        List<CompositionOutcomeResponse> refused,
        List<CompositionFindingResponse> findings) {
}
