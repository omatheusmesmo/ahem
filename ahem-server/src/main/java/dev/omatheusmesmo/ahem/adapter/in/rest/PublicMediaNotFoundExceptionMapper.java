package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import dev.omatheusmesmo.ahem.application.media.PublicMediaNotFoundException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class PublicMediaNotFoundExceptionMapper extends ExceptionMapperBase<PublicMediaNotFoundException> {

    @Inject
    public PublicMediaNotFoundExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(PublicMediaNotFoundException exception) {
        return ProblemType.MEDIA_LINK_NOT_FOUND.problem().build();
    }
}
