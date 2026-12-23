package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.oauth.PastedTokenRefusedException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class PastedTokenRefusedExceptionMapper extends ExceptionMapperBase<PastedTokenRefusedException> {

    @Inject
    public PastedTokenRefusedExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(PastedTokenRefusedException exception) {
        return ProblemType.RULE_VIOLATED.problem()
                .withDetail(exception.getMessage()).build();
    }
}
