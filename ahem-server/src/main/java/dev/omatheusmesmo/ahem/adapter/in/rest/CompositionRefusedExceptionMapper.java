package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.api.CompositionFindingResponse;
import dev.omatheusmesmo.ahem.api.CompositionOutcomeResponse;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionRefusedException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;
import io.quarkus.runtime.annotations.RegisterForReflection;

@Provider
@RegisterForReflection(targets = { CompositionFindingResponse.class, CompositionOutcomeResponse.class })
public class CompositionRefusedExceptionMapper extends ExceptionMapperBase<CompositionRefusedException> {

    @Inject
    public CompositionRefusedExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(CompositionRefusedException exception) {
        List<CompositionFindingResponse> findings = CompositionResponses.findings(exception.findings());
        List<CompositionOutcomeResponse> refused = CompositionResponses.outcomes(exception.refused());
        return ProblemType.COMPOSITION_REFUSED.problem()
                .withDetail(exception.getMessage())
                .with("findings", findings)
                .with("refused", refused)
                .build();
    }
}
