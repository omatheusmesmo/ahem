package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.media.UploadRefusedException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class UploadRefusedExceptionMapper extends ExceptionMapperBase<UploadRefusedException> {

    @Inject
    public UploadRefusedExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(UploadRefusedException exception) {
        ProblemType type = switch (exception.reason()) {
            case LENGTH_MISMATCH -> ProblemType.UPLOAD_LENGTH_MISMATCH;
            case TOO_LARGE -> ProblemType.UPLOAD_TOO_LARGE;
        };
        return type.problem().withDetail(exception.getMessage()).build();
    }
}
