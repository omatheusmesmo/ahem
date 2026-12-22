package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;

import dev.omatheusmesmo.ahem.api.CompositionFindingResponse;
import dev.omatheusmesmo.ahem.api.CompositionOutcomeResponse;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionOutcome;
import dev.omatheusmesmo.ahem.domain.CompositionFinding;

/**
 * Shared by the composition resource and the problem of a refused apply.
 */
final class CompositionResponses {

    private CompositionResponses() {
    }

    static List<CompositionFindingResponse> findings(List<CompositionFinding> findings) {
        return findings.stream()
                .map(finding -> new CompositionFindingResponse(finding.severity().name(), finding.accountId(),
                        finding.field(), finding.limit(), finding.found(), finding.excess(), finding.message()))
                .toList();
    }

    static List<CompositionOutcomeResponse> outcomes(List<CompositionOutcome> outcomes) {
        return outcomes.stream()
                .map(outcome -> new CompositionOutcomeResponse(outcome.accountId(), outcome.publicationId(),
                        outcome.reason()))
                .toList();
    }
}
