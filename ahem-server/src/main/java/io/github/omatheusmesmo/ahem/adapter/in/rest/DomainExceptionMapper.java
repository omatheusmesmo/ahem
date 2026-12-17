package io.github.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import io.github.omatheusmesmo.ahem.domain.DomainException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

/**
 * A business rule rejected the request.
 */
@Provider
public class DomainExceptionMapper extends ExceptionMapperBase<DomainException> {

    @Inject
    public DomainExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(DomainException exception) {
        return HttpProblem.builder().withStatus(422).withTitle("Unprocessable Content").withDetail(exception.getMessage())
                .build();
    }
}
