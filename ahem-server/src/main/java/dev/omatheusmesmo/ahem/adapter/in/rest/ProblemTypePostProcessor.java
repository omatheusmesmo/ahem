package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.validation.ConstraintViolationException;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemDocument;
import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.ProblemContext;
import io.quarkiverse.httpproblem.postprocessing.ProblemPostProcessor;

/**
 * RFC 9457 lets a problem omit {@code type} when it is {@code about:blank}. Ahem always writes it, so
 * that clients can rely on the field. A Bean Validation failure has a type of its own.
 */
@ApplicationScoped
public class ProblemTypePostProcessor implements ProblemPostProcessor {

    private static final String BROKEN_FIELDS = "The request breaks the field rules listed in violations.";

    @Override
    public int priority() {
        return 98;
    }

    @Override
    public HttpProblem apply(HttpProblem problem, ProblemContext context) {
        if (problem.getType() != null) {
            return problem;
        }
        if (context.cause instanceof ConstraintViolationException
                && problem.getStatusCode() == ProblemType.INVALID_REQUEST.status()) {
            return HttpProblem.builder(problem)
                    .withType(ProblemType.INVALID_REQUEST.uri())
                    .withTitle(ProblemType.INVALID_REQUEST.title())
                    .withDetail(BROKEN_FIELDS)
                    .build();
        }
        return HttpProblem.builder(problem).withType(ProblemDocument.ABOUT_BLANK).build();
    }
}
