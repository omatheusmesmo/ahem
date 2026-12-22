package dev.omatheusmesmo.ahem.application.content.composition;

import java.util.List;

import dev.omatheusmesmo.ahem.domain.CompositionFinding;

public record CompositionApplyResult(List<CompositionOutcome> created, List<CompositionOutcome> updated,
        List<CompositionOutcome> skipped, List<CompositionOutcome> refused, List<CompositionFinding> findings) {
}
