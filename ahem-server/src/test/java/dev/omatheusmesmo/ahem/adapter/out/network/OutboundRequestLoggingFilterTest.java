package dev.omatheusmesmo.ahem.adapter.out.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.Arrays;

import jakarta.ws.rs.client.ClientRequestContext;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInBinaryUploadClient;
import dev.omatheusmesmo.ahem.adapter.out.network.x.XPublishingApiClient;
import dev.omatheusmesmo.ahem.adapter.out.network.youtube.YouTubeResumableUploadClient;
import dev.omatheusmesmo.ahem.adapter.out.notify.WebhookRestClient;

class OutboundRequestLoggingFilterTest {

    @ParameterizedTest
    @ValueSource(classes = { WebhookRestClient.class, LinkedInBinaryUploadClient.class, YouTubeResumableUploadClient.class })
    void addressGivenAtRunTimeIsNeverWritten(Class<?> client) {
        for (Method method : client.getDeclaredMethods()) {
            assertEquals("{url}", OutboundRequestLoggingFilter.pathTemplate(calling(method)), method::getName);
        }
    }

    @Test
    void callWithoutAKnownMethodDoesNotFallBackToItsAddress() {
        assertEquals("{url}", OutboundRequestLoggingFilter.pathTemplate(mock(ClientRequestContext.class)));
    }

    @Test
    void parametersInThePathStayAsPlaceholders() {
        Method lookup = Arrays.stream(XPublishingApiClient.class.getDeclaredMethods())
                .filter(method -> OutboundRequestLoggingFilter.pathTemplate(calling(method)).contains("{"))
                .findFirst().orElseThrow();

        assertEquals("/2/users/{userId}/tweets", OutboundRequestLoggingFilter.pathTemplate(calling(lookup)));
    }

    private static ClientRequestContext calling(Method method) {
        ClientRequestContext context = mock(ClientRequestContext.class);
        when(context.getProperty("org.eclipse.microprofile.rest.client.invokedMethod")).thenReturn(method);
        return context;
    }
}
