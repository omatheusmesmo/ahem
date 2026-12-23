package dev.omatheusmesmo.ahem.application.kits;

import java.util.List;

import dev.omatheusmesmo.ahem.api.CompositionOutcomeResponse;
import dev.omatheusmesmo.ahem.api.KitCompositionFindingResponse;

/** A composition of the kit has an error, so nothing of the kit was imported. */
public class KitCompositionRefusedException extends RuntimeException {

    private final transient List<KitCompositionFindingResponse> findings;
    private final transient List<CompositionOutcomeResponse> refused;

    KitCompositionRefusedException(List<KitCompositionFindingResponse> findings,
            List<CompositionOutcomeResponse> refused) {
        super("Nothing was imported: " + refused.size() + " composition targets cannot be composed. Fix the errors"
                + " in the findings.");
        this.findings = List.copyOf(findings);
        this.refused = List.copyOf(refused);
    }

    public List<KitCompositionFindingResponse> findings() {
        return findings;
    }

    public List<CompositionOutcomeResponse> refused() {
        return refused;
    }
}
