package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.application.media.InsufficientStorageException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class InsufficientStorageExceptionMapper extends ExceptionMapperBase<InsufficientStorageException> {

    @Inject
    public InsufficientStorageExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(InsufficientStorageException exception) {
        return HttpProblem.builder().withStatus(507).withTitle("Insufficient Storage")
                .withDetail(exception.getMessage()).build();
    }
}
