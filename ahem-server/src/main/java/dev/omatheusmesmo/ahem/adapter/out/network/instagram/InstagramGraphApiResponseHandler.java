package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.application.logging.LogText;
import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.application.publishing.RetryAfterParser;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;

/**
 * Maps an Instagram Graph error payload to an engine result. Code 190 means the token must be
 * replaced (reconnect the account). Code 1 and codes 4, 17, 32 and 613 are retryable. Code 10 and
 * codes 200 to 299 are permission errors. HTTP 429 and server errors are retryable; other Graph
 * errors are fatal and must not be retried.
 */
@ApplicationScoped
class InstagramGraphApiResponseHandler {

    private static final int MAX_MESSAGE = 500;

    private final Clock clock;

    InstagramGraphApiResponseHandler(Clock clock) {
        this.clock = clock;
    }

    StepResult toStepResult(WebApplicationException failure) {
        return toStepResult(inspect(failure));
    }

    Failure inspect(WebApplicationException failure) {
        Response response = failure.getResponse();
        if (response == null) {
            return new Failure(0, null, null, null, null, null, null);
        }
        int status = response.getStatus();
        String body = readBody(response);
        JqValue error = parseBody(body).getField("error");
        JqValue codeValue = error.getField("code");
        JqValue subcodeValue = error.getField("error_subcode");
        JqValue messageValue = error.getField("message");
        JqValue userMessageValue = error.getField("error_user_msg");
        JqValue userTitleValue = error.getField("error_user_title");
        Integer code = codeValue.isNull() ? null : codeValue.asInt(0);
        Integer subcode = subcodeValue.isNull() ? null : subcodeValue.asInt(0);
        String message = messageValue.isNull() ? null : messageValue.asText();
        String userMessage = userMessageValue.isNull() ? null : userMessageValue.asText();
        String userTitle = userTitleValue.isNull() ? null : userTitleValue.asText();
        return new Failure(status, code, subcode, message, userMessage, userTitle, retryAfter(response));
    }

    StepResult toStepResult(Failure failure) {
        if (failure.status() == 0) {
            return new StepResult.Fatal("Instagram Graph API call failed");
        }
        return classify(failure);
    }

    CollectResult toCollectResult(Failure failure) {
        if (failure.status() == 0) {
            return new CollectResult.Unavailable("Instagram Graph API call failed");
        }
        String detail = detail(failure.code(), failure.subcode(), failure.errorMessage(), failure.status());
        if (failure.isTokenError()) {
            return new CollectResult.Retryable(detail + " Reconnect the account.", failure.retryAfter());
        }
        Integer code = failure.code();
        if (code != null && (code == 1 || code == 4 || code == 17 || code == 32 || code == 613)) {
            return new CollectResult.Retryable(detail, failure.retryAfter());
        }
        if (failure.status() == 429 || (failure.status() >= 500 && failure.status() < 600)) {
            return new CollectResult.Retryable(detail, failure.retryAfter());
        }
        return new CollectResult.Unavailable(detail);
    }

    record Failure(int status, Integer code, Integer subcode, String message, String userMessage, String userTitle,
            Duration retryAfter) {

        String errorMessage() {
            return message != null && !message.isBlank() ? message : userMessage;
        }

        /**
         * What Meta wrote for the user, without its final period, when it adds something to the error message.
         */
        Optional<String> explanation() {
            if (userMessage == null || userMessage.isBlank() || userMessage.equals(errorMessage())) {
                return Optional.empty();
            }
            String text = userMessage.strip();
            return Optional.of(text.endsWith(".") ? text.substring(0, text.length() - 1) : text);
        }

        boolean isTokenError() {
            return status == 401 || (code != null && code == 190);
        }

        boolean rejectedParameter(String parameter) {
            if (code == null || code != 100 || status < 400 || status >= 500) {
                return false;
            }
            String lower = combinedErrorText();
            if (!lower.contains(parameter.toLowerCase(Locale.ROOT))) {
                return false;
            }
            return lower.contains("unsupported") || lower.contains("not supported") || lower.contains("invalid")
                    || lower.contains("unknown parameter") || lower.contains("unrecognized");
        }

        Optional<String> rejectedMetric(List<String> requestedMetrics) {
            if (requestedMetrics == null || requestedMetrics.isEmpty() || code == null || code != 100
                    || status < 400 || status >= 500) {
                return Optional.empty();
            }
            String lower = combinedErrorText();
            if (!isUnsupportedOrInvalidMetricIndicator(lower)) {
                return Optional.empty();
            }
            List<String> ordered = requestedMetrics.stream()
                    .filter(metric -> metric != null && !metric.isBlank())
                    .sorted(Comparator.comparingInt(String::length).reversed())
                    .toList();
            for (String metric : ordered) {
                if (mentionsToken(lower, metric.toLowerCase(Locale.ROOT))) {
                    return Optional.of(metric);
                }
            }
            return Optional.empty();
        }

        private String combinedErrorText() {
            return ((message == null ? "" : message) + " " + (userMessage == null ? "" : userMessage)
                    + " " + (userTitle == null ? "" : userTitle)).toLowerCase(Locale.ROOT);
        }

        private static boolean isUnsupportedOrInvalidMetricIndicator(String lower) {
            return lower.contains("unsupported")
                    || lower.contains("not supported")
                    || lower.contains("invalid")
                    || lower.contains("unknown")
                    || lower.contains("unrecognized")
                    || lower.contains("deprecated")
                    || lower.contains("must be one of")
                    || lower.contains("cannot be requested")
                    || lower.contains("not available");
        }

        private static boolean mentionsToken(String text, String token) {
            int from = 0;
            while (from <= text.length() - token.length()) {
                int index = text.indexOf(token, from);
                if (index < 0) {
                    return false;
                }
                boolean boundaryBefore = index == 0 || !isMetricChar(text.charAt(index - 1));
                int end = index + token.length();
                boolean boundaryAfter = end == text.length() || !isMetricChar(text.charAt(end));
                if (boundaryBefore && boundaryAfter) {
                    return true;
                }
                from = index + 1;
            }
            return false;
        }

        private static boolean isMetricChar(char character) {
            return (character >= 'a' && character <= 'z')
                    || (character >= '0' && character <= '9')
                    || character == '_';
        }
    }

    private StepResult classify(Failure failure) {
        int status = failure.status();
        Integer code = failure.code();
        Duration retryAfter = failure.retryAfter();
        String summary = detail(code, failure.subcode(), failure.errorMessage(), status);
        if (code != null && code == 190) {
            return new StepResult.NeedsAttention(summary + " Reconnect the account.");
        }
        String detail = failure.explanation()
                .map(explanation -> summary + ". " + LogText.truncate(explanation, MAX_MESSAGE))
                .orElse(summary);
        if (code != null && (code == 1 || code == 4 || code == 17 || code == 32 || code == 613)) {
            return new StepResult.Retryable(detail, retryAfter);
        }
        if (code == null && status == 429) {
            return new StepResult.Retryable(detail, retryAfter);
        }
        if (code != null && (code == 10 || (code >= 200 && code <= 299))) {
            return new StepResult.NeedsAttention(detail);
        }
        if (status == 429 || (status >= 500 && status < 600)) {
            return new StepResult.Retryable(detail, retryAfter);
        }
        return new StepResult.Fatal(detail);
    }

    private static String detail(Integer code, Integer subcode, String message, int status) {
        String text = message != null && !message.isBlank()
                ? LogText.truncate(message, MAX_MESSAGE)
                : "Instagram Graph API returned HTTP " + status;
        if (code == null) {
            return text;
        }
        if (subcode == null) {
            return text + " (code " + code + ")";
        }
        return text + " (code " + code + ", subcode " + subcode + ")";
    }

    private Duration retryAfter(Response response) {
        Duration retryAfter = RetryAfterParser.parseRetryAfter(response.getHeaderString("retry-after"), clock);
        Duration businessUseCaseDelay = RetryAfterParser
                .parseInstagramBusinessUseCaseDelay(response.getHeaderString("x-business-use-case-usage"));
        return RetryAfterParser.max(retryAfter, businessUseCaseDelay);
    }

    private String readBody(Response response) {
        if (!response.hasEntity()) {
            return null;
        }
        Object entity = response.getEntity();
        if (entity instanceof String text) {
            return text;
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
}
