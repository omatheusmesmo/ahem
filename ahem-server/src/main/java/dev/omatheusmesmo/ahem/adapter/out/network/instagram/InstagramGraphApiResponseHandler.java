package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Maps an Instagram Graph error payload to an engine result. Code 190 means the token must be
 * replaced (reconnect the account). Code 1 and codes 4, 17, 32 and 613 are retryable. Code 10 and
 * codes 200 to 299 are permission errors. HTTP 429 and server errors are retryable; other Graph
 * errors are fatal and must not be retried.
 */
@ApplicationScoped
class InstagramGraphApiResponseHandler {

    private final JsonMapper jsonMapper;
    private final Clock clock;

    InstagramGraphApiResponseHandler(JsonMapper jsonMapper, Clock clock) {
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    StepResult toStepResult(WebApplicationException failure) {
        return toStepResult(inspect(failure));
    }

    Failure inspect(WebApplicationException failure) {
        Response response = failure.getResponse();
        if (response == null) {
            return new Failure(0, null, null, null, null, null, null, null);
        }
        int status = response.getStatus();
        String body = readBody(response);
        JsonNode error = parseBody(body).path("error");
        Integer code = error.hasNonNull("code") ? error.get("code").asInt() : null;
        Integer subcode = error.hasNonNull("error_subcode") ? error.get("error_subcode").asInt() : null;
        String message = error.hasNonNull("message") ? error.get("message").asText() : null;
        String userMessage = error.hasNonNull("error_user_msg") ? error.get("error_user_msg").asText() : null;
        String userTitle = error.hasNonNull("error_user_title") ? error.get("error_user_title").asText() : null;
        return new Failure(status, code, subcode, message, userMessage, userTitle, retryAfter(response), body);
    }

    StepResult toStepResult(Failure failure) {
        if (failure.status() == 0) {
            return new StepResult.Fatal("Instagram Graph API call failed");
        }
        return classify(failure.status(), failure.code(), failure.subcode(), failure.message(), failure.retryAfter(),
                failure.rawBody());
    }

    record Failure(int status, Integer code, Integer subcode, String message, String userMessage, String userTitle,
            Duration retryAfter, String rawBody) {

        boolean rejectedParameter(String parameter) {
            if (code == null || code != 100 || status < 400 || status >= 500) {
                return false;
            }
            String lower = ((message == null ? "" : message) + " " + (userMessage == null ? "" : userMessage)
                    + " " + (userTitle == null ? "" : userTitle)).toLowerCase(Locale.ROOT);
            if (!lower.contains(parameter.toLowerCase(Locale.ROOT))) {
                return false;
            }
            return lower.contains("unsupported") || lower.contains("not supported") || lower.contains("invalid")
                    || lower.contains("unknown parameter") || lower.contains("unrecognized");
        }
    }

    private StepResult classify(int status, Integer code, Integer subcode, String message, Duration retryAfter,
            String rawBody) {
        String detail = detail(code, subcode, message, rawBody, status);
        if (code != null && code == 190) {
            return new StepResult.NeedsAttention(detail + " Reconnect the account.");
        }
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

    private static String detail(Integer code, Integer subcode, String message, String rawBody, int status) {
        String text = message != null && !message.isBlank() ? message : null;
        if (text == null && rawBody != null && !rawBody.isBlank()) {
            text = rawBody;
        }
        if (text == null) {
            text = "Instagram Graph API returned HTTP " + status;
        }
        if (code == null) {
            return sanitize(text);
        }
        if (subcode == null) {
            return sanitize(text + " (code " + code + ")");
        }
        return sanitize(text + " (code " + code + ", subcode " + subcode + ")");
    }

    static String sanitize(String detail) {
        String withoutMediaToken = detail.replaceAll("(?i)(/public/media/)[^/?\\s\"']+", "$1[redacted]");
        return withoutMediaToken.replaceAll("(?i)(access_token[=:\\s]+)[^&,\\s\"}]+", "$1[redacted]");
    }

    private Duration retryAfter(Response response) {
        Optional<String> header = Optional.ofNullable(response.getHeaderString("retry-after"));
        Duration retryAfter = header.map(this::parseRetryAfter).filter(Objects::nonNull).orElse(null);
        Duration businessUseCaseDelay = businessUseCaseDelay(response);
        if (retryAfter == null) {
            return businessUseCaseDelay;
        }
        if (businessUseCaseDelay == null || retryAfter.compareTo(businessUseCaseDelay) >= 0) {
            return retryAfter;
        }
        return businessUseCaseDelay;
    }

    private Duration parseRetryAfter(String value) {
        String header = value.trim();
        try {
            return Duration.ofSeconds(Math.max(0, Long.parseLong(header)));
        } catch (NumberFormatException ignored) {
            try {
                Instant retryAt = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                Duration delay = Duration.between(clock.instant(), retryAt);
                return delay.isNegative() ? Duration.ZERO : delay;
            } catch (DateTimeParseException invalid) {
                return null;
            }
        }
    }

    private Duration businessUseCaseDelay(Response response) {
        String header = response.getHeaderString("x-business-use-case-usage");
        if (header == null || header.isBlank()) {
            return null;
        }
        JsonNode usage = parseBody(header);
        Duration longestDelay = null;
        for (JsonNode group : usage) {
            for (JsonNode limit : group) {
                long minutes = limit.path("estimated_time_to_regain_access").asLong(-1);
                if (minutes > 0) {
                    Duration delay = Duration.ofMinutes(minutes);
                    if (longestDelay == null || delay.compareTo(longestDelay) > 0) {
                        longestDelay = delay;
                    }
                }
            }
        }
        return longestDelay;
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

    private JsonNode parseBody(String body) {
        if (body == null || body.isBlank()) {
            return jsonMapper.createObjectNode();
        }
        try {
            return jsonMapper.readTree(body);
        } catch (RuntimeException ignored) {
            return jsonMapper.createObjectNode();
        }
    }
}
