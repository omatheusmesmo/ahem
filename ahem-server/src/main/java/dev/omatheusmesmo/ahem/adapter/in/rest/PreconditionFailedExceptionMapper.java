package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.PreconditionFailedException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class PreconditionFailedExceptionMapper extends ExceptionMapperBase<PreconditionFailedException> {

    @Inject
    public PreconditionFailedExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(PreconditionFailedException exception) {
        return ProblemType.PRECONDITION_FAILED.problem()
                .withDetail(exception.getMessage()).build();
    }
}
