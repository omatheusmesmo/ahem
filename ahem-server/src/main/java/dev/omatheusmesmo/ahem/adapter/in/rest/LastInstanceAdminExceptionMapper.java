package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.security.LastInstanceAdminException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class LastInstanceAdminExceptionMapper extends ExceptionMapperBase<LastInstanceAdminException> {

    @Inject
    public LastInstanceAdminExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(LastInstanceAdminException exception) {
        return ProblemType.LAST_INSTANCE_ADMIN.problem().withDetail(exception.getMessage())
                .build();
    }
}
