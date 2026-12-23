package dev.omatheusmesmo.ahem.adapter.out.network.x;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.time.Clock;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.port.MetricsPort.CollectResult;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;

class XApiResponseHandlerTest {

    private final XApiResponseHandler handler = new XApiResponseHandler(Clock.systemUTC());

    @Test
    void theMessageAndCodeOfTheNetworkAreTheReason() {
        StepResult result = handler.toStepResult(failure(400,
                "{\"errors\":[{\"code\":324,\"message\":\"Invalid media\"}],\"user\":\"someone\"}"));

        assertEquals("Invalid media (code 324)", assertInstanceOf(StepResult.Fatal.class, result).reason());
    }

    @Test
    void aBodyWithoutAMessageIsNotTheReason() {
        String body = "<html><body>person@example.test</body></html>";

        StepResult step = handler.toStepResult(failure(400, body));
        CollectResult collected = handler.toCollectResult(failure(503, body));

        assertEquals("X API rejected the request with HTTP 400",
                assertInstanceOf(StepResult.Fatal.class, step).reason());
        assertEquals("X API returned HTTP 503",
                assertInstanceOf(CollectResult.Retryable.class, collected).reason());
    }

    private static WebApplicationException failure(int status, String body) {
        return new WebApplicationException(Response.status(status).entity(body).build());
    }
}
