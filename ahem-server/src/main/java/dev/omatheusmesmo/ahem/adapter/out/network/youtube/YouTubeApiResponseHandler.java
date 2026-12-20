package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaClock;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ApplicationScoped
class YouTubeApiResponseHandler {

    private static final Set<String> QUOTA_REASONS = Set.of(
            "quotaexceeded",
            "dailylimitexceeded",
            "uploadlimitexceeded",
            "dailylimitexceededunreg");

    private static final Set<String> RATE_LIMIT_REASONS = Set.of(
            "ratelimitexceeded",
            "userratelimitexceeded");

    private static final Set<String> NON_RETRYABLE_REASONS = Set.of(
            "forbidden",
            "insufficientpermissions",
            "invalidtitle",
            "invaliddescription",
            "invalidtags",
            "invalidvideometadata",
            "invalidcategoryid",
            "duplicate",
            "copyright",
            "policyviolation",
            "youtubesignuprequired",
            "videonotfound",
            "badrequest");

    private final JsonMapper jsonMapper;
    private final Clock clock;

    YouTubeApiResponseHandler(JsonMapper jsonMapper, Clock clock) {
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    StepResult toStepResult(WebApplicationException failure) {
        Response response = failure.getResponse();
        return toStepResult(response.getStatus(), readBody(response), response.getHeaderString("Retry-After"));
    }

    StepResult toStepResult(int status, String body, String retryAfterHeader) {
        JsonNode root = parseBody(body);
        String reason = firstErrorReason(root);
        String normalizedReason = reason == null ? "" : reason.toLowerCase(Locale.ROOT);
        String message = firstErrorMessage(root, body);

        if (QUOTA_REASONS.contains(normalizedReason)) {
            Duration wait = YouTubeQuotaClock.untilNextPacificMidnight(clock.instant());
            String detail = message != null ? message : "YouTube API quota exceeded";
            return new StepResult.Retryable(detail + " (retrying after next Pacific midnight)", wait);
        }
        if (status == 401 || "autherror".equals(normalizedReason)) {
            return new StepResult.NeedsAttention("YouTube access token is invalid or revoked; reconnect the account");
        }
        if (status == 403 && NON_RETRYABLE_REASONS.contains(normalizedReason)) {
            return new StepResult.Fatal(message != null ? message : "YouTube rejected the request: " + reason);
        }
        if (status == 429 || RATE_LIMIT_REASONS.contains(normalizedReason)) {
            Duration retryAfter = parseRetryAfter(retryAfterHeader).orElse(Duration.ofMinutes(1));
            return new StepResult.Retryable(message != null ? message : "YouTube rate limit exceeded", retryAfter);
        }
        if (status >= 500) {
            Duration retryAfter = parseRetryAfter(retryAfterHeader).orElse(null);
            return new StepResult.Retryable(message != null ? message : "YouTube API returned HTTP " + status,
                    retryAfter);
        }
        if (status == 403 || status == 400 || status == 404 || status == 410) {
            String fallback = "YouTube API rejected the request with HTTP " + status;
            return new StepResult.Fatal(message != null && !message.isBlank() ? message : fallback);
        }
        return new StepResult.Fatal(message != null && !message.isBlank()
                ? message
                : "YouTube API rejected the request with HTTP " + status);
    }

    String extractVideoId(String json) {
        JsonNode root = parseBody(json);
        JsonNode id = root.get("id");
        return id == null || id.isNull() || id.asText().isBlank() ? null : id.asText();
    }

    boolean isInvalidGrant(String body) {
        JsonNode root = parseBody(body);
        JsonNode error = root.get("error");
        if (error != null && "invalid_grant".equalsIgnoreCase(error.asText())) {
            return true;
        }
        return body != null && body.toLowerCase(Locale.ROOT).contains("invalid_grant");
    }

    private Optional<Duration> parseRetryAfter(String header) {
        if (header == null || header.isBlank()) {
            return Optional.empty();
        }
        String trimmed = header.trim();
        try {
            long seconds = Long.parseLong(trimmed);
            return Optional.of(Duration.ofSeconds(Math.max(0, seconds)));
        } catch (NumberFormatException ignored) {
            try {
                Instant reset = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                Duration wait = Duration.between(clock.instant(), reset);
                return Optional.of(wait.isNegative() ? Duration.ZERO : wait);
            } catch (DateTimeParseException invalid) {
                return Optional.empty();
            }
        }
    }

    static String readBody(Response response) {
        if (response == null || !response.hasEntity()) {
            return null;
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

    private static String firstErrorReason(JsonNode root) {
        JsonNode error = root.get("error");
        if (error == null || error.isNull()) {
            return null;
        }
        JsonNode errors = error.get("errors");
        if (errors != null && errors.isArray() && !errors.isEmpty()) {
            JsonNode reason = errors.get(0).get("reason");
            if (reason != null && !reason.isNull() && !reason.asText().isBlank()) {
                return reason.asText();
            }
        }
        JsonNode status = error.get("status");
        return status == null || status.isNull() ? null : status.asText();
    }

    private static String firstErrorMessage(JsonNode root, String rawBody) {
        JsonNode error = root.get("error");
        if (error != null && !error.isNull()) {
            JsonNode message = error.get("message");
            if (message != null && !message.isNull() && !message.asText().isBlank()) {
                return message.asText();
            }
            JsonNode errors = error.get("errors");
            if (errors != null && errors.isArray() && !errors.isEmpty()) {
                JsonNode nested = errors.get(0).get("message");
                if (nested != null && !nested.isNull() && !nested.asText().isBlank()) {
                    return nested.asText();
                }
            }
        }
        return rawBody == null || rawBody.isBlank() ? null : rawBody;
    }
}
