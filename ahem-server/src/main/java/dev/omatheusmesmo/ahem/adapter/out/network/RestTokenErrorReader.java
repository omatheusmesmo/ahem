package dev.omatheusmesmo.ahem.adapter.out.network;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.application.port.TokenErrorReader;
import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqMapper;

/**
 * The {@code error} field of RFC 6749 section 5.2, and the {@code error.errors[].reason} field of the Google APIs.
 * The rest of the body is dropped, because it may repeat what was sent.
 */
@ApplicationScoped
public class RestTokenErrorReader implements TokenErrorReader {

    private final JqMapper mapper;

    RestTokenErrorReader(JqMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<String> errorCode(RuntimeException failure) {
        return answer(failure).flatMap(response -> body(response, TokenError.class)).map(TokenError::error);
    }

    @Override
    public Optional<Refusal> refusal(RuntimeException failure) {
        return answer(failure).map(response -> new Refusal(response.getStatus(), reason(response)));
    }

    private String reason(Response response) {
        return body(response, ApiError.class)
                .map(ApiError::error)
                .map(ApiErrorDetail::errors)
                .flatMap(errors -> errors.stream()
                        .filter(Objects::nonNull)
                        .map(ApiErrorItem::reason)
                        .filter(Objects::nonNull)
                        .findFirst())
                .orElse(null);
    }

    private static Optional<Response> answer(RuntimeException failure) {
        return failure instanceof WebApplicationException web
                ? Optional.ofNullable(web.getResponse())
                : Optional.empty();
    }

    private <T> Optional<T> body(Response response, Class<T> type) {
        if (!response.hasEntity()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(mapper.fromJson(response.readEntity(String.class), type));
        } catch (RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    @JqMapped
    record TokenError(String error) {
    }

    @JqMapped
    record ApiError(ApiErrorDetail error) {
    }

    @JqMapped
    record ApiErrorDetail(List<ApiErrorItem> errors) {
    }

    @JqMapped
    record ApiErrorItem(String reason) {
    }
}
