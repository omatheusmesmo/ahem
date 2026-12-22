package dev.omatheusmesmo.ahem.cli;

import java.util.List;

import dev.omatheusmesmo.ahem.api.CompositionFindingResponse;
import dev.omatheusmesmo.ahem.api.CompositionOutcomeResponse;

/** The problem the server answers when findings keep a composition from being applied. */
record CompositionProblem(
        String title,
        String detail,
        String instance,
        List<CompositionOutcomeResponse> refused,
        List<CompositionFindingResponse> findings) {
}
