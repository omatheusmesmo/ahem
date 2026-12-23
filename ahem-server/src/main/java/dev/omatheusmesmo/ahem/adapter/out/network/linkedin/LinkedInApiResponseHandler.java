package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import java.time.Clock;
import java.time.Duration;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.out.network.NetworkErrorText;
import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.application.publishing.RetryAfterParser;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;

@ApplicationScoped
class LinkedInApiResponseHandler {

    private static final String RESTLI_PROTOCOL = "2.0.0";

    private final Clock clock;

    LinkedInApiResponseHandler(Clock clock) {
        this.clock = clock;
    }

    static String restliProtocolVersion() {
        return RESTLI_PROTOCOL;
    }

    StepResult toStepResult(WebApplicationException failure) {
        Response response = failure.getResponse();
        int status = response.getStatus();
        String body = readBody(response);
        JqValue root = parseBody(body);
        String message = errorText(root);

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

    CollectResult toCollectResult(WebApplicationException failure) {
        Response response = failure.getResponse();
        int status = response.getStatus();
        String body = readBody(response);
        JqValue root = parseBody(body);
        String message = errorText(root);

        if (status == 403) {
            String suffix = message != null && !message.isBlank() ? ": " + message : "";
            return new CollectResult.Unavailable(
                    "LinkedIn analytics permission revoked or denied (HTTP 403)" + suffix);
        }
        if (status == 401) {
            return new CollectResult.Unavailable(
                    message != null ? message : "LinkedIn access token is not valid; reconnect the account");
        }
        if (status == 429 || status >= 500) {
            Duration retryAfter = retryAfter(response, status);
            String reason = message != null ? message : "LinkedIn API returned HTTP " + status;
            return new CollectResult.Retryable(reason, retryAfter);
        }
        return new CollectResult.Unavailable(
                message != null ? message : "LinkedIn API rejected the analytics request with HTTP " + status);
    }

    private Duration retryAfter(Response response, int status) {
        Duration parsed = RetryAfterParser.parseRetryAfter(response.getHeaderString("retry-after"), clock);
        if (parsed != null) {
            return parsed;
        }
        if (status == 429) {
            return Duration.ofMinutes(1);
        }
        return null;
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

    private static String errorText(JqValue root) {
        String message = NetworkErrorText.first(root.getField("message"), root.getField("errorDetail"));
        String code = NetworkErrorText.first(root.getField("code"), root.getField("serviceErrorCode"));
        return NetworkErrorText.describe("LinkedIn API", message, code);
    }
}
