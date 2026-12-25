package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.List;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.domain.AudienceNotApplicableException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * A field of the request does not fit the publication, so the answer names it like a validation failure.
 */
@Provider
@RegisterForReflection(targets = AudienceNotApplicableExceptionMapper.Violation.class)
public class AudienceNotApplicableExceptionMapper extends ExceptionMapperBase<AudienceNotApplicableException> {

    @Inject
    public AudienceNotApplicableExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(AudienceNotApplicableException exception) {
        return ProblemType.INVALID_REQUEST.problem()
                .withDetail(exception.getMessage())
                .with("violations", List.of(new Violation(exception.field(), exception.getMessage())))
                .build();
    }

    public record Violation(String field, String message) {
    }
}
