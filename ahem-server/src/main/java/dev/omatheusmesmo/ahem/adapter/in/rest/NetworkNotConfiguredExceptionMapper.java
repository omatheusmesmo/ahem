package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.application.oauth.NetworkNotConfiguredException;
import io.quarkiverse.httpproblem.ExceptionMapperBase;
import io.quarkiverse.httpproblem.HttpProblem;
import io.quarkiverse.httpproblem.postprocessing.PostProcessorsRegistry;

@Provider
public class NetworkNotConfiguredExceptionMapper extends ExceptionMapperBase<NetworkNotConfiguredException> {

    @Inject
    public NetworkNotConfiguredExceptionMapper(PostProcessorsRegistry postProcessors) {
        super(postProcessors);
    }

    @Override
    protected HttpProblem toProblem(NetworkNotConfiguredException exception) {
        return HttpProblem.builder().withStatus(422).withTitle("Unprocessable Content")
                .withDetail(exception.getMessage()).build();
    }
}
