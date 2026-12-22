package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.util.Collection;
import java.util.Objects;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;
import org.jboss.logging.Logger.Level;

import dev.omatheusmesmo.ahem.application.logging.LogField;
import dev.omatheusmesmo.ahem.application.logging.LogFields;
import dev.omatheusmesmo.ahem.application.logging.LogText;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.ProblemContext;
import io.quarkiverse.httpproblem.postprocessing.ProblemPostProcessor;
import io.quarkiverse.httpproblem.validation.Violation;

/**
 * Logs why a request was refused or failed. It replaces the logger of the {@code quarkus-http-problem} extension,
 * which writes the request path as it came, public media tokens included. The path is on the {@code ahem.access}
 * line with the same request id.
 */
@ApplicationScoped
public class ProblemLogPostProcessor implements ProblemPostProcessor {

    static final String MESSAGE = "request problem";

    private static final Logger LOG = Logger.getLogger(ProblemLogPostProcessor.class);
    private static final int MAX_REASON_LENGTH = 300;

    @Override
    public int priority() {
        return LOG_PRIORITY;
    }

    @Override
    public HttpProblem apply(HttpProblem problem, ProblemContext context) {
        int status = problem.getStatusCode();
        LogFields.event("request.problem")
                .and(LogField.STATUS, status)
                .and(LogField.REASON, reasonOf(problem))
                .and(LogField.VIOLATIONS, violationsOf(problem))
                .log(LOG, levelOf(status), MESSAGE, status >= 500 ? context.cause : null);
        return problem;
    }

    private static Level levelOf(int status) {
        if (status == 500) {
            return Level.ERROR;
        }
        return status > 500 ? Level.WARN : Level.INFO;
    }

    private static String reasonOf(HttpProblem problem) {
        String reason = problem.getDetail() == null ? problem.getTitle() : problem.getDetail();
        return reason == null ? null : LogText.truncate(reason, MAX_REASON_LENGTH);
    }

    private static String violationsOf(HttpProblem problem) {
        if (!(problem.getParameters().get("violations") instanceof Collection<?> violations)) {
            return null;
        }
        String fields = violations.stream()
                .map(ProblemLogPostProcessor::fieldOf)
                .filter(Objects::nonNull)
                .collect(Collectors.joining(","));
        return LogText.truncate(fields, MAX_REASON_LENGTH);
    }

    private static String fieldOf(Object violation) {
        return violation instanceof Violation named ? named.field : null;
    }
}
