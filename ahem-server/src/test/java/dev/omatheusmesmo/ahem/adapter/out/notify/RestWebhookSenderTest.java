package dev.omatheusmesmo.ahem.adapter.out.notify;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;

import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;

import dev.omatheusmesmo.ahem.application.port.WebhookSender;
import dev.omatheusmesmo.ahem.support.CapturedLog;
import dev.omatheusmesmo.ahem.support.InjectWebhookServer;
import dev.omatheusmesmo.ahem.support.WebhookTestResource;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@QuarkusTestResource(WebhookTestResource.class)
class RestWebhookSenderTest {

    @InjectWebhookServer
    WireMockServer webhookServer;

    @Inject
    WebhookSender sender;

    /**
     * A chat service answers a delivery with a body, such as {@code ok}.
     */
    @Test
    void aDeliveryAnsweredWithABodyIsDelivered() {
        String path = "/hooks/answering-" + UUID.randomUUID();
        webhookServer.stubFor(post(urlEqualTo(path))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/plain").withBody("ok")));
        URI target = URI.create(webhookServer.baseUrl() + path);

        assertDoesNotThrow(() -> sender.send(target, "security.alert", null, "{}"));

        webhookServer.verify(1, postRequestedFor(urlEqualTo(path)));
    }

    @Test
    void aDeliveryWithoutAnAnswerLogsItsCauseAndNotTheAddress() {
        String path = "/hooks/resetting-" + UUID.randomUUID();
        webhookServer.stubFor(post(urlEqualTo(path)).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
        URI target = URI.create(webhookServer.baseUrl() + path);

        CapturedLog log = CapturedLog.open();
        try {
            assertThrows(ProcessingException.class, () -> sender.send(target, "security.alert", null, "{}"));

            String logged = log.text();
            assertTrue(logged.contains("Webhook delivery got no answer for event security.alert: "), logged);
            assertFalse(logged.contains(path), logged);
        } finally {
            log.close();
        }
    }

    @Test
    void aRefusedDeliveryLogsTheStatusOfTheAnswerAndNotTheAddress() {
        String path = "/hooks/refusing-" + UUID.randomUUID();
        webhookServer.stubFor(post(urlEqualTo(path)).willReturn(aResponse().withStatus(400)));
        URI target = URI.create(webhookServer.baseUrl() + path);

        CapturedLog log = CapturedLog.open();
        try {
            assertThrows(WebApplicationException.class, () -> sender.send(target, "security.alert", null, "{}"));

            String logged = log.text();
            assertTrue(logged.contains("Webhook endpoint returned HTTP 400 for event security.alert"), logged);
            assertFalse(logged.contains(path), logged);
        } finally {
            log.close();
        }
    }
}
