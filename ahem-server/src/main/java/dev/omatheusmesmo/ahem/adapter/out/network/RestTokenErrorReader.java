package dev.omatheusmesmo.ahem.adapter.out.network;

import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.application.port.TokenErrorReader;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqMapper;

/**
 * The {@code error} field of RFC 6749 section 5.2. The rest of the body is dropped, because it may repeat
 * what was sent.
 */
@ApplicationScoped
public class RestTokenErrorReader implements TokenErrorReader {

    private final JqMapper mapper;

    RestTokenErrorReader(JqMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<String> errorCode(RuntimeException failure) {
        if (!(failure instanceof WebApplicationException web)) {
            return Optional.empty();
        }
        Response response = web.getResponse();
        if (response == null || !response.hasEntity()) {
            return Optional.empty();
        }
        try {
            TokenError body = mapper.fromJson(response.readEntity(String.class), TokenError.class);
            return Optional.ofNullable(body == null ? null : body.error());
        } catch (RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    @JqMapped
    record TokenError(String error) {
    }
}
