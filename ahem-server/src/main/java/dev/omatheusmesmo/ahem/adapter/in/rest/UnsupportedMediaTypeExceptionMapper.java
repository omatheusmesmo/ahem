package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.media.UnsupportedMediaTypeException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class UnsupportedMediaTypeExceptionMapper extends ExceptionMapperBase<UnsupportedMediaTypeException> {

    @Inject
    public UnsupportedMediaTypeExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(UnsupportedMediaTypeException exception) {
        return ProblemType.UNSUPPORTED_MEDIA_FILE.problem()
                .withDetail(exception.getMessage()).build();
    }
}
