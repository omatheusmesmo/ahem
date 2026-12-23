package dev.omatheusmesmo.ahem.adapter.in.problem;

import java.util.List;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.ProblemContext;
import io.quarkiverse.httpproblem.postprocessing.ProblemPostProcessor;
import io.quarkiverse.httpproblem.validation.Violation;

/**
 * Adds the {@code errorId} to every problem a mapper produces and logs the failure under it. It runs
 * last, so it sees the final type and instance. A 500 gets a fixed detail: nothing of an unexpected
 * exception reaches the client.
 */
@ApplicationScoped
public class ErrorIdPostProcessor implements ProblemPostProcessor {

    static final String UNEXPECTED = "Ahem failed unexpectedly. Search the server log for the errorId to find the"
            + " cause.";

    private static final int CLIENT_ERROR = 400;
    private static final int INTERNAL_ERROR = 500;

    @Override
    public int priority() {
        return LOG_PRIORITY;
    }

    @Override
    public HttpProblem apply(HttpProblem problem, ProblemContext context) {
        int status = problem.getStatusCode();
        if (status < CLIENT_ERROR) {
            return problem;
        }
        String errorId = ProblemLog.newErrorId();
        HttpProblem.Builder builder = HttpProblem.builder(problem).with("errorId", errorId);
        if (status == INTERNAL_ERROR) {
            builder.withDetail(UNEXPECTED);
        }
        HttpProblem identified = builder.build();
        ProblemLog.write(errorId, status, String.valueOf(identified.getType()), context.path, logged(identified),
                context.cause);
        return identified;
    }

    private static String logged(HttpProblem problem) {
        if (problem.getParameters().get("violations") instanceof List<?> violations) {
            return violations.stream()
                    .filter(Violation.class::isInstance)
                    .map(Violation.class::cast)
                    .map(violation -> violation.field + ": " + violation.message)
                    .collect(Collectors.joining("; "));
        }
        return problem.getDetail();
    }
}
