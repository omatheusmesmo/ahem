package dev.omatheusmesmo.ahem.adapter.out.network.instagram;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;

class InstagramGraphApiResponseHandlerTest {

    private final InstagramGraphApiResponseHandler handler = new InstagramGraphApiResponseHandler(
            Clock.fixed(Instant.parse("2026-12-19T20:00:00Z"), ZoneOffset.UTC));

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
    void transientUnknownGraphErrorIsRetryableAndHonoursRetryAfter() {
        StepResult result = handler.toStepResult(graphError(400, 1, null, "An unknown error occurred", "8"));

        StepResult.Retryable retryable = assertInstanceOf(StepResult.Retryable.class, result);
        assertEquals(Duration.ofSeconds(8), retryable.retryAfter());
    }

    @Test
    void http429WithoutAGraphCodeIsRetryable() {
        Response response = Response.status(429).entity("too many").header("Retry-After", "5").build();
        StepResult result = handler.toStepResult(new WebApplicationException(response));

        StepResult.Retryable retryable = assertInstanceOf(StepResult.Retryable.class, result);
        assertEquals(Duration.ofSeconds(5), retryable.retryAfter());
    }

    @Test
    void rateLimitHonoursBusinessUseCaseResetAndHttpDate() {
        Response response = Response.status(429)
                .entity("{\"error\":{\"code\":4,\"message\":\"Application request limit reached\"}}")
                .header("Retry-After", "3")
                .header("X-Business-Use-Case-Usage",
                        "{\"business-id\":[{\"type\":\"instagram\",\"estimated_time_to_regain_access\":9},"
                                + "{\"type\":\"instagram\",\"estimated_time_to_regain_access\":5}]}")
                .build();
        StepResult.Retryable rateLimited = assertInstanceOf(StepResult.Retryable.class,
                handler.toStepResult(new WebApplicationException(response)));
        assertEquals(Duration.ofMinutes(9), rateLimited.retryAfter());

        String retryAt = DateTimeFormatter.RFC_1123_DATE_TIME.format(
                ZonedDateTime.ofInstant(Instant.parse("2026-12-19T20:00:20Z"), ZoneOffset.UTC));
        Response dateResponse = Response.status(429).entity("too many").header("Retry-After", retryAt).build();
        StepResult.Retryable dateLimited = assertInstanceOf(StepResult.Retryable.class,
                handler.toStepResult(new WebApplicationException(dateResponse)));
        assertEquals(Duration.ofSeconds(20), dateLimited.retryAfter());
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

    @Test
    void theExplanationForTheUserFollowsAVagueMessage() {
        Response vague = Response.status(400)
                .entity("{\"error\":{\"message\":\"Invalid parameter\",\"code\":100,\"error_subcode\":2207028,"
                        + "\"error_user_msg\":\"Carousels need at least 2 photos.\"}}")
                .build();
        Response onlyForTheUser = Response.status(400)
                .entity("{\"error\":{\"code\":100,\"error_user_msg\":\"Carousels need at least 2 photos.\"}}")
                .build();

        assertEquals("Invalid parameter (code 100, subcode 2207028). Carousels need at least 2 photos",
                assertInstanceOf(StepResult.Fatal.class, handler.toStepResult(new WebApplicationException(vague)))
                        .reason());
        assertEquals("Carousels need at least 2 photos. (code 100)",
                assertInstanceOf(StepResult.Fatal.class,
                        handler.toStepResult(new WebApplicationException(onlyForTheUser))).reason());
    }

    @Test
    void identifiesOnlyExplicitUnsupportedAiLabelErrorsAndRedactsBearerValues() {
        Response unsupported = Response.status(400)
                .entity("{\"error\":{\"code\":100,\"message\":\"Unsupported parameter\","
                        + "\"error_user_msg\":\"is_ai_generated is not supported\"}}")
                .build();
        InstagramGraphApiResponseHandler.Failure unsupportedFailure = handler.inspect(
                new WebApplicationException(unsupported));
        assertTrue(unsupportedFailure.rejectedParameter("is_ai_generated"));

        InstagramGraphApiResponseHandler.Failure permissionFailure = handler.inspect(
                graphError(403, 10, null, "Permission denied", null));
        assertFalse(permissionFailure.rejectedParameter("is_ai_generated"));

        Response leakedValues = Response.status(400)
                .entity("{\"error\":{\"code\":100,\"message\":\"Invalid /public/media/signed-token/video.mp4 "
                        + "access_token=secret-token\"}}")
                .build();
        StepResult.Fatal fatal = assertInstanceOf(StepResult.Fatal.class,
                handler.toStepResult(new WebApplicationException(leakedValues)));
        assertFalse(fatal.reason().contains("signed-token"));
        assertFalse(fatal.reason().contains("secret-token"));
    }

    @Test
    void identifiesRejectedInsightMetricAndMapsMetricsCollectErrors() {
        List<String> requested = List.of("views", "reach", "likes", "profile_visits", "follows");
        Response rejected = Response.status(400)
                .entity("{\"error\":{\"code\":100,\"message\":\"(#100) The following metrics are not supported: profile_visits\"}}")
                .build();
        InstagramGraphApiResponseHandler.Failure rejectedFailure = handler.inspect(new WebApplicationException(rejected));
        assertEquals(Optional.of("profile_visits"), rejectedFailure.rejectedMetric(requested));

        Response unrelatedWord = Response.status(400)
                .entity("{\"error\":{\"code\":100,\"message\":\"Invalid preview parameter\"}}")
                .build();
        InstagramGraphApiResponseHandler.Failure unrelatedFailure = handler
                .inspect(new WebApplicationException(unrelatedWord));
        assertTrue(unrelatedFailure.rejectedMetric(List.of("views")).isEmpty());

        InstagramGraphApiResponseHandler.Failure tokenFailure = handler
                .inspect(graphError(400, 190, 463, "Error validating access token", null));
        assertTrue(tokenFailure.isTokenError());
        CollectResult.Retryable tokenRetry = assertInstanceOf(CollectResult.Retryable.class,
                handler.toCollectResult(tokenFailure));
        assertTrue(tokenRetry.reason().contains("Reconnect the account"));

        InstagramGraphApiResponseHandler.Failure rateLimited = handler
                .inspect(graphError(400, 4, null, "Application request limit reached", "12"));
        CollectResult.Retryable rateRetry = assertInstanceOf(CollectResult.Retryable.class,
                handler.toCollectResult(rateLimited));
        assertEquals(Duration.ofSeconds(12), rateRetry.retryAfter());

        InstagramGraphApiResponseHandler.Failure permissionDenied = handler
                .inspect(graphError(403, 10, null, "Permission denied", null));
        assertInstanceOf(CollectResult.Unavailable.class, handler.toCollectResult(permissionDenied));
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

    @Test
    void aBodyWithoutAMessageIsNotTheReason() {
        Response response = Response.status(400).entity("<html><body>person@example.test</body></html>").build();

        StepResult result = handler.toStepResult(new WebApplicationException(response));

        assertEquals("Instagram Graph API returned HTTP 400",
                assertInstanceOf(StepResult.Fatal.class, result).reason());
    }
}
