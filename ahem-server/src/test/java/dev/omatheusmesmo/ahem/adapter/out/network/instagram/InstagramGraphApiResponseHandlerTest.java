package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import tools.jackson.databind.json.JsonMapper;

class InstagramGraphApiResponseHandlerTest {

    private final InstagramGraphApiResponseHandler handler = new InstagramGraphApiResponseHandler(
            JsonMapper.builder().build());

    @Test
    void tokenErrorAsksToReconnect() {
        StepResult result = handler.toStepResult(graphError(400, 190, 463, "Error validating access token", null));

        StepResult.NeedsAttention attention = assertInstanceOf(StepResult.NeedsAttention.class, result);
        assertEquals(true, attention.reason().contains("Reconnect the account"));
        assertEquals(true, attention.reason().contains("code 190"));
        assertEquals(true, attention.reason().contains("subcode 463"));
    }

    @Test
    void rateLimitCodesAreRetryableAndHonourRetryAfter() {
        for (int code : new int[] { 4, 17, 32, 613 }) {
            StepResult result = handler.toStepResult(graphError(400, code, null, "Application request limit reached", "12"));
            StepResult.Retryable retryable = assertInstanceOf(StepResult.Retryable.class, result);
            assertEquals(Duration.ofSeconds(12), retryable.retryAfter());
        }
    }

    @Test
    void http429WithoutAGraphCodeIsRetryable() {
        Response response = Response.status(429).entity("too many").header("Retry-After", "5").build();
        StepResult result = handler.toStepResult(new WebApplicationException(response));

        StepResult.Retryable retryable = assertInstanceOf(StepResult.Retryable.class, result);
        assertEquals(Duration.ofSeconds(5), retryable.retryAfter());
    }

    @Test
    void serverErrorsAreRetryableAndHonourRetryAfter() {
        Response response = Response.status(503).entity("temporarily unavailable")
                .header("Retry-After", "15").build();
        StepResult result = handler.toStepResult(new WebApplicationException(response));

        StepResult.Retryable retryable = assertInstanceOf(StepResult.Retryable.class, result);
        assertEquals(Duration.ofSeconds(15), retryable.retryAfter());
    }

    @Test
    void permissionErrorsNeedAttention() {
        for (int code : new int[] { 10, 200, 299 }) {
            StepResult result = handler.toStepResult(graphError(403, code, 33, "permission denied", null));
            StepResult.NeedsAttention attention = assertInstanceOf(StepResult.NeedsAttention.class, result);
            assertEquals(false, attention.reason().contains("Reconnect the account"));
            assertEquals(true, attention.reason().contains("code " + code));
        }
    }

    @Test
    void otherGraphErrorsAreFatal() {
        StepResult invalid = handler.toStepResult(graphError(400, 100, 2207010, "Invalid parameter", null));
        assertInstanceOf(StepResult.Fatal.class, invalid);

        StepResult outsidePermissionRange = handler.toStepResult(graphError(400, 300, null, "not a permission", null));
        assertInstanceOf(StepResult.Fatal.class, outsidePermissionRange);

        StepResult.Retryable withoutHeader = assertInstanceOf(StepResult.Retryable.class,
                handler.toStepResult(graphError(400, 4, null, "limit", null)));
        assertNull(withoutHeader.retryAfter());
    }

    private static WebApplicationException graphError(int status, int code, Integer subcode, String message,
            String retryAfter) {
        String subcodeJson = subcode == null ? "" : ",\"error_subcode\":" + subcode;
        String body = "{\"error\":{\"message\":\"" + message + "\",\"type\":\"OAuthException\",\"code\":" + code
                + subcodeJson + "}}";
        Response.ResponseBuilder builder = Response.status(status).entity(body);
        if (retryAfter != null) {
            builder.header("Retry-After", retryAfter);
        }
        return new WebApplicationException(builder.build());
    }
}
