package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.net.URI;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.logging.LogText;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.ProblemContext;
import io.quarkiverse.httpproblem.postprocessing.ProblemPostProcessor;

/**
 * The {@code instance} of a problem is the request path, which for a ticket upload holds the ticket. It runs after
 * the instance is filled in and before the failure is logged.
 */
@ApplicationScoped
public class UploadTicketInstancePostProcessor implements ProblemPostProcessor {

    @Override
    public int priority() {
        return 97;
    }

    @Override
    public HttpProblem apply(HttpProblem problem, ProblemContext context) {
        URI instance = problem.getInstance();
        if (instance == null) {
            return problem;
        }
        String masked = LogText.maskUploadTicket(instance.toString());
        if (masked.equals(instance.toString())) {
            return problem;
        }
        return HttpProblem.builder(problem).withInstance(URI.create(masked)).build();
    }
}
