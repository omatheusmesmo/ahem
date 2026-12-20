package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;

@ApplicationScoped
class LinkedInApiResponseHandler {

    private static final String RESTLI_PROTOCOL = "2.0.0";

    static String restliProtocolVersion() {
        return RESTLI_PROTOCOL;
    }

    StepResult toStepResult(WebApplicationException failure) {
        Response response = failure.getResponse();
        int status = response.getStatus();
        String body = readBody(response);
        JqValue root = parseBody(body);
        String message = firstMessage(root, body);

        if (status == 401) {
            return new StepResult.NeedsAttention(
                    message != null ? message : "LinkedIn access token is not valid; reconnect the account");
        }
        if (status == 429 || status >= 500) {
            Duration retryAfter = retryAfter(response, status);
            String reason = message != null ? message : "LinkedIn API returned HTTP " + status;
            return new StepResult.Retryable(reason, retryAfter);
        }
        if (status == 400 || status == 422) {
            return new StepResult.Fatal(message != null ? message
                    : "LinkedIn API rejected the request with HTTP "
                            + status);
        }
        return new StepResult.Fatal(message != null ? message
                : "LinkedIn API rejected the request with HTTP "
                        + status);
    }

    private Duration retryAfter(Response response, int status) {
        Optional<String> retryHeader = optionalHeader(response, "retry-after");
        if (retryHeader.isPresent()) {
            try {
                long seconds = Long.parseLong(retryHeader.get().trim());
                return Duration.ofSeconds(Math.max(0, seconds));
            } catch (NumberFormatException ignored) {
                try {
                    Instant reset = Instant.parse(retryHeader.get().trim());
                    Duration wait = Duration.between(Instant.now(), reset);
                    return wait.isNegative() ? Duration.ZERO : wait;
                } catch (Exception ignoredAgain) {
                }
            }
        }
        if (status == 429) {
            return Duration.ofMinutes(1);
        }
        return null;
    }

    private static Optional<String> optionalHeader(Response response, String name) {
        return Optional.ofNullable(response.getHeaderString(name));
    }

    private String readBody(Response response) {
        if (!response.hasEntity()) {
            return null;
        }
        try {
            return response.readEntity(String.class);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private JqValue parseBody(String body) {
        if (body == null || body.isBlank()) {
            return JqValues.parse("{}");
        }
        try {
            return JqValues.parse(body);
        } catch (RuntimeException ignored) {
            return JqValues.parse("{}");
        }
    }

    private static String firstMessage(JqValue root, String rawBody) {
        JqValue message = root.getField("message");
        if (!message.isNull()) {
            return message.asText();
        }
        JqValue errorDetail = root.getField("errorDetail");
        if (!errorDetail.isNull()) {
            return errorDetail.asText();
        }
        return rawBody;
    }
}
