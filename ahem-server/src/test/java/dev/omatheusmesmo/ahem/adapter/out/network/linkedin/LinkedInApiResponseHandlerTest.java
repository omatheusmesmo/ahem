package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;

class LinkedInApiResponseHandlerTest {

    private final LinkedInApiResponseHandler handler = new LinkedInApiResponseHandler(Clock.systemUTC());

    @Test
    void theMessageAndCodeOfTheNetworkAreTheReason() {
        StepResult result = handler.toStepResult(failure(422,
                "{\"message\":\"Duplicate post\",\"serviceErrorCode\":100,\"email\":\"a@example.test\"}"));

        assertEquals("Duplicate post (code 100)", assertInstanceOf(StepResult.Fatal.class, result).reason());
    }

    @Test
    void aBodyWithoutAMessageIsNotTheReason() {
        for (String body : new String[] { "<html><body>person@example.test</body></html>",
                "{\"request\":{\"author\":\"person@example.test\"}}" }) {
            StepResult step = handler.toStepResult(failure(400, body));
            CollectResult collected = handler.toCollectResult(failure(500, body));

            assertEquals("LinkedIn API rejected the request with HTTP 400",
                    assertInstanceOf(StepResult.Fatal.class, step).reason());
            assertEquals("LinkedIn API returned HTTP 500",
                    assertInstanceOf(CollectResult.Retryable.class, collected).reason());
        }
    }

    @Test
    void aLongMessageWithATokenIsCutAndMasked() {
        StepResult result = handler.toStepResult(failure(400,
                "{\"message\":\"Bad access_token=abc123secret " + "word ".repeat(2000) + "\"}"));

        String reason = assertInstanceOf(StepResult.Fatal.class, result).reason();
        assertTrue(reason.length() <= 510, reason);
        assertTrue(reason.startsWith("Bad access_token=[redacted] word"), reason);
    }

    private static WebApplicationException failure(int status, String body) {
        return new WebApplicationException(Response.status(status).entity(body).build());
    }
}
