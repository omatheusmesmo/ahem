package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.media.MediaInUseException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class MediaInUseExceptionMapper extends ExceptionMapperBase<MediaInUseException> {

    @Inject
    public MediaInUseExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(MediaInUseException exception) {
        return ProblemType.MEDIA_IN_USE.problem()
                .withDetail(exception.getMessage()).build();
    }
}
