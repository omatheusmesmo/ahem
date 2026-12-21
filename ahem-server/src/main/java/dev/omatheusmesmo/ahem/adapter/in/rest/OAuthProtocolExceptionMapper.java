package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

import dev.omatheusmesmo.ahem.application.security.oauth.OAuthProtocolException;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.quarkus.runtime.annotations.RegisterForReflection;

@Provider
public class OAuthProtocolExceptionMapper implements ExceptionMapper<OAuthProtocolException> {

    private final JqMapper json;

    public OAuthProtocolExceptionMapper(JqMapper json) {
        this.json = json;
    }

    @Override
    public Response toResponse(OAuthProtocolException exception) {
        String body = json.toJson(new OAuthErrorResponse(exception.error(), exception.description()));
        return Response.status(exception.status())
                .type(MediaType.APPLICATION_JSON)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .entity(body)
                .build();
    }

    @JqMapped
    @RegisterForReflection
    public record OAuthErrorResponse(String error, @JqName("error_description") String errorDescription) {
    }
}
