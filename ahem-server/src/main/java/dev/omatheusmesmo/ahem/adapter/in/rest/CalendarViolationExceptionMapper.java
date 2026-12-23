package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.CalendarViolationException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class CalendarViolationExceptionMapper extends ExceptionMapperBase<CalendarViolationException> {

    @Inject
    public CalendarViolationExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(CalendarViolationException exception) {
        return ProblemType.CALENDAR_RULE_VIOLATED.problem().withDetail(exception.getMessage()).build();
    }
}
