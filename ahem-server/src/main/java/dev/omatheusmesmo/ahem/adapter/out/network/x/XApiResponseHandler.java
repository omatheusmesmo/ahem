package dev.omatheusmesmo.ahem.adapter.out.network.x;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ApplicationScoped
class XApiResponseHandler {

    private final JsonMapper jsonMapper;

    XApiResponseHandler(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    StepResult toStepResult(WebApplicationException failure) {
        Response response = failure.getResponse();
        int status = response.getStatus();
        String body = readBody(response);
        JsonNode root = parseBody(body);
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

    private static boolean isDuplicate(String detail, String body) {
        String combined = ((detail != null ? detail : "") + " " + (body != null ? body : "")).toLowerCase(Locale.ROOT);
        return combined.contains("duplicate");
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
                    return Duration.between(Instant.now(), reset).isNegative()
                            ? Duration.ZERO
                            : Duration.between(Instant.now(), reset);
                } catch (Exception ignoredAgain) {
                }
            }
        }
        if (status == 429) {
            return optionalHeader(response, "x-rate-limit-reset")
                    .map(value -> {
                        try {
                            long epochSeconds = Long.parseLong(value);
                            Duration wait = Duration.between(Instant.now(), Instant.ofEpochSecond(epochSeconds));
                            return wait.isNegative() ? Duration.ZERO : wait;
                        } catch (NumberFormatException invalid) {
                            return Duration.ofMinutes(1);
                        }
                    })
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

    private static String textAt(JsonNode root, String field) {
        JsonNode node = root.get(field);
        return node == null || node.isNull() ? null : node.asText();
    }

    private static String firstErrorDetail(JsonNode root, String rawBody) {
        JsonNode detail = root.get("detail");
        if (detail != null && !detail.isNull()) {
            return detail.asText();
        }
        JsonNode errors = root.get("errors");
        if (errors != null && errors.isArray() && !errors.isEmpty()) {
            JsonNode first = errors.get(0);
            if (first.has("detail")) {
                return first.get("detail").asText();
            }
            if (first.has("message")) {
                return first.get("message").asText();
            }
        }
        return rawBody;
    }
}
