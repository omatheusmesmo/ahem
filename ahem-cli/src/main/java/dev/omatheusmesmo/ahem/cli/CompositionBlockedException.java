package dev.omatheusmesmo.ahem.cli;

import java.util.List;

import dev.omatheusmesmo.ahem.api.CompositionOutcomeResponse;
import dev.omatheusmesmo.ahem.api.KitCompositionFindingResponse;

public class CompositionBlockedException extends CliException {

    private final transient List<CompositionOutcomeResponse> refused;
    private final transient List<KitCompositionFindingResponse> findings;

    CompositionBlockedException(int status, CompositionProblem problem) {
        super(BLOCKED, status, problem.title(), problem.detail(), problem.instance());
        this.refused = List.copyOf(problem.refused());
        this.findings = List.copyOf(problem.findings());
    }

    public List<CompositionOutcomeResponse> refused() {
        return refused;
    }

    public List<KitCompositionFindingResponse> findings() {
        return findings;
    }
}
