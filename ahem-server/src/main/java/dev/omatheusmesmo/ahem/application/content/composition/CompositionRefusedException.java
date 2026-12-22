package dev.omatheusmesmo.ahem.application.content.composition;

import java.util.List;

import dev.omatheusmesmo.ahem.domain.CompositionFinding;

/**
 * A target has an error, so nothing was written.
 */
public class CompositionRefusedException extends RuntimeException {

    private final transient List<CompositionFinding> findings;
    private final transient List<CompositionOutcome> refused;

    public CompositionRefusedException(List<CompositionFinding> findings, List<CompositionOutcome> refused) {
        super("Nothing was written: " + refused.size() + " of the targets cannot be composed. Fix the errors in"
                + " the findings, or apply only the valid targets.");
        this.findings = List.copyOf(findings);
        this.refused = List.copyOf(refused);
    }

    public List<CompositionFinding> findings() {
        return findings;
    }

    public List<CompositionOutcome> refused() {
        return refused;
    }
}
