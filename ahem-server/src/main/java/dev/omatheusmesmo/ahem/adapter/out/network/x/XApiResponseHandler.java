package dev.omatheusmesmo.ahem.adapter.out.network.x;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.application.publishing.RetryAfterParser;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;

@ApplicationScoped
class XApiResponseHandler {

    private final Clock clock;

    XApiResponseHandler(Clock clock) {
        this.clock = clock;
    }

    StepResult toStepResult(WebApplicationException failure) {
        Response response = failure.getResponse();
        int status = response.getStatus();
        String body = readBody(response);
        JqValue root = parseBody(body);
        String type = textAt(root, "type");
        String detail = firstErrorDetail(root, body);

        if (status == 402 || type != null && type.contains("credits-depleted")) {
            return new StepResult.NeedsAttention(detail != null ? detail : "X API credits depleted");
        }
        if (status == 429 && type != null && type.contains("usage-capped")) {
            return new StepResult.NeedsAttention(detail != null ? detail : "X monthly usage cap reached");
        }
        if (status == 429 || status >= 500) {
            Duration retryAfter = retryAfter(response, status);
            String reason = detail != null ? detail : "X API returned HTTP " + status;
            return new StepResult.Retryable(reason, retryAfter);
        }
        if (status == 403 && isDuplicate(detail, body)) {
            return new StepResult.Fatal(detail != null ? detail : "Duplicate X post content");
        }
        if (status == 401) {
            return new StepResult.NeedsAttention("X access token is not valid; reconnect the account");
        }
        return new StepResult.Fatal(detail != null ? detail : "X API rejected the request with HTTP " + status);
    }

    CollectResult toCollectResult(WebApplicationException failure) {
        Response response = failure.getResponse();
        int status = response.getStatus();
        String body = readBody(response);
        JqValue root = parseBody(body);
        String type = textAt(root, "type");
        String detail = firstErrorDetail(root, body);

        if (status == 402 || type != null && type.contains("credits-depleted")) {
            return new CollectResult.Unavailable(detail != null ? detail : "X API credits depleted");
        }
        if (status == 429 && type != null && type.contains("usage-capped")) {
            return new CollectResult.Unavailable(detail != null ? detail : "X monthly usage cap reached");
        }
        if (status == 429 || status >= 500) {
            Duration retryAfter = retryAfter(response, status);
            String reason = detail != null ? detail : "X API returned HTTP " + status;
            return new CollectResult.Retryable(reason, retryAfter);
        }
        if (status == 401) {
            return new CollectResult.Unavailable("X access token is not valid; reconnect the account");
        }
        return new CollectResult.Unavailable(detail != null ? detail : "X API rejected the request with HTTP " + status);
    }

    private static boolean isDuplicate(String detail, String body) {
        String combined = ((detail != null ? detail : "") + " " + (body != null ? body : "")).toLowerCase(Locale.ROOT);
        return combined.contains("duplicate");
    }

    private Duration retryAfter(Response response, int status) {
        Duration parsed = RetryAfterParser.parseRetryAfter(response.getHeaderString("retry-after"), clock);
        if (parsed != null) {
            return parsed;
        }
        if (status == 429) {
            return optionalHeader(response, "x-rate-limit-reset")
                    .map(value -> RetryAfterParser.parseEpochSecondsReset(value, clock, Duration.ofMinutes(1)))
                    .orElse(Duration.ofMinutes(1));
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

    private static String textAt(JqValue root, String field) {
        JqValue value = root.getField(field);
        return value.isNull() ? null : value.asText();
    }

    private static String firstErrorDetail(JqValue root, String rawBody) {
        JqValue detail = root.getField("detail");
        if (!detail.isNull()) {
            return detail.asText();
        }
        JqValue errors = root.getField("errors");
        if (errors.isArray() && !errors.isEmpty()) {
            JqValue first = errors.getElement(0);
            if (first.has("detail")) {
                return first.getField("detail").asText();
            }
            if (first.has("message")) {
                return first.getField("message").asText();
            }
        }
        return rawBody;
    }
}
