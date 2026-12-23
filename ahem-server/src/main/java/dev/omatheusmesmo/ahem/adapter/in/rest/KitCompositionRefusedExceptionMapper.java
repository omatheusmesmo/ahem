package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.api.CompositionOutcomeResponse;
import dev.omatheusmesmo.ahem.api.KitCompositionFindingResponse;
import dev.omatheusmesmo.ahem.application.kits.KitCompositionRefusedException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;
import io.quarkus.runtime.annotations.RegisterForReflection;

@Provider
@RegisterForReflection(targets = { KitCompositionFindingResponse.class, CompositionOutcomeResponse.class })
public class KitCompositionRefusedExceptionMapper extends ExceptionMapperBase<KitCompositionRefusedException> {

    @Inject
    public KitCompositionRefusedExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(KitCompositionRefusedException exception) {
        return ProblemType.COMPOSITION_REFUSED.problem()
                .withDetail(exception.getMessage())
                .with("findings", exception.findings())
                .with("refused", exception.refused())
                .build();
    }
}
