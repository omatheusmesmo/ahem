package dev.omatheusmesmo.ahem.adapter.out.network.youtube;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaClock;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;

class YouTubeApiResponseHandlerTest {

    private static final Instant NOW = Instant.parse("2026-12-17T20:00:00Z");

    private final YouTubeApiResponseHandler handler = new YouTubeApiResponseHandler(
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void quotaExceededRetriesAfterNextPacificMidnight() {
        String body = """
                {"error":{"code":403,"message":"The request cannot be completed because you have exceeded your quota.",
                "errors":[{"reason":"quotaExceeded","domain":"youtube.quota"}]}}
                """;
        StepResult result = handler.toStepResult(403, body, null);
        StepResult.Retryable retryable = assertInstanceOf(StepResult.Retryable.class, result);
        assertEquals(YouTubeQuotaClock.untilNextPacificMidnight(NOW), retryable.retryAfter());
        assertTrue(retryable.retryAfter().compareTo(Duration.ofHours(1)) > 0);
    }

    @Test
    void policyDuplicateAndCopyrightRejectionsAreFatal() {
        for (String reason : new String[] { "duplicate", "copyright", "policyViolation", "insufficientPermissions" }) {
            String body = """
                    {"error":{"code":403,"message":"Rejected: %s","errors":[{"reason":"%s"}]}}
                    """.formatted(reason, reason);
            StepResult result = handler.toStepResult(403, body, null);
            assertInstanceOf(StepResult.Fatal.class, result, "Expected Fatal for reason " + reason);
        }
    }

    @Test
    void rateLimitHonoursRetryAfterHeader() {
        StepResult result = handler.toStepResult(429, "", "120");
        StepResult.Retryable retryable = assertInstanceOf(StepResult.Retryable.class, result);
        assertEquals(Duration.ofSeconds(120), retryable.retryAfter());
    }

    @Test
    void authErrorRequestsReauth() {
        StepResult result = handler.toStepResult(401, "", null);
        assertInstanceOf(StepResult.NeedsAttention.class, result);
    }

    @Test
    void detectsInvalidGrantPayload() {
        assertTrue(handler.isInvalidGrant("{\"error\":\"invalid_grant\",\"error_description\":\"Token expired\"}"));
    }

    @Test
    void aBodyWithoutAMessageIsNotTheReason() {
        StepResult result = handler.toStepResult(400, "<html><body>person@example.test</body></html>", null);

        assertEquals("YouTube API rejected the request with HTTP 400",
                assertInstanceOf(StepResult.Fatal.class, result).reason());
    }
}
