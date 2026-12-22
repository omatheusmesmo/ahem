package dev.omatheusmesmo.ahem.cli;

import java.util.List;

import dev.omatheusmesmo.ahem.api.CompositionOutcomeResponse;
import dev.omatheusmesmo.ahem.api.KitCompositionFindingResponse;

/** The problem the server answers when findings keep a composition from being applied. */
record CompositionProblem(
        String title,
        String detail,
        String instance,
        List<CompositionOutcomeResponse> refused,
        List<KitCompositionFindingResponse> findings) {
}
