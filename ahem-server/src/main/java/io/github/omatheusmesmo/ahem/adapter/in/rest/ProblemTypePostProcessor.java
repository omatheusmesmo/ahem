package io.github.omatheusmesmo.ahem.adapter.in.rest;

import java.net.URI;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.ProblemContext;
import io.quarkiverse.httpproblem.postprocessing.ProblemPostProcessor;

/**
 * RFC 9457 lets a problem omit {@code type} when it is {@code about:blank}. Ahem always writes it, so
 * that clients can rely on the field.
 */
@ApplicationScoped
public class ProblemTypePostProcessor implements ProblemPostProcessor {

    private static final URI ABOUT_BLANK = URI.create("about:blank");

    @Override
    public int priority() {
        return 98;
    }

    @Override
    public HttpProblem apply(HttpProblem problem, ProblemContext context) {
        if (problem.getType() != null) {
            return problem;
        }
        return HttpProblem.builder(problem).withType(ABOUT_BLANK).build();
    }
}
