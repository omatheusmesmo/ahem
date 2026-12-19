package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import java.time.Duration;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Maps an Instagram Graph error payload to an engine result. Code 190 means the token must be
 * replaced (reconnect the account). Codes 4, 17, 32 and 613 are rate limits. Code 10 and codes
 * 200 to 299 are permission errors. HTTP 429 and server errors are retryable; other Graph errors
 * are fatal and must not be retried.
 */
@ApplicationScoped
class InstagramGraphApiResponseHandler {

    private final JsonMapper jsonMapper;

    InstagramGraphApiResponseHandler(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    StepResult toStepResult(WebApplicationException failure) {
        Response response = failure.getResponse();
        if (response == null) {
            return new StepResult.Fatal("Instagram Graph API call failed");
        }
        int status = response.getStatus();
        String body = readBody(response);
        JsonNode error = parseBody(body).path("error");
        Integer code = error.hasNonNull("code") ? error.get("code").asInt() : null;
        Integer subcode = error.hasNonNull("error_subcode") ? error.get("error_subcode").asInt() : null;
        String message = error.hasNonNull("message") ? error.get("message").asText() : null;
        return classify(status, code, subcode, message, retryAfter(response), body);
    }

    private StepResult classify(int status, Integer code, Integer subcode, String message, Duration retryAfter,
            String rawBody) {
        String detail = detail(code, subcode, message, rawBody, status);
        if (code != null && code == 190) {
            return new StepResult.NeedsAttention(detail + " Reconnect the account.");
        }
        if (code != null && (code == 4 || code == 17 || code == 32 || code == 613)) {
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
            return text;
        }
        if (subcode == null) {
            return text + " (code " + code + ")";
        }
        return text + " (code " + code + ", subcode " + subcode + ")";
    }

    private Duration retryAfter(Response response) {
        Optional<String> header = Optional.ofNullable(response.getHeaderString("retry-after"));
        if (header.isEmpty()) {
            return null;
        }
        try {
            long seconds = Long.parseLong(header.get().trim());
            return Duration.ofSeconds(Math.max(0, seconds));
        } catch (NumberFormatException ignored) {
            return null;
        }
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
