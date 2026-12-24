package dev.omatheusmesmo.ahem.application.notify;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.InjectWebhookServer;
import dev.omatheusmesmo.ahem.support.SecurityTestResource;
import dev.omatheusmesmo.ahem.support.WebhookTestResource;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@QuarkusTestResource(WebhookTestResource.class)
@TestProfile(WebhookNotifierIT.WebhookProfile.class)
class SecurityAlertNotifierIT {

    @InjectWebhookServer
    WireMockServer webhookServer;

    @Test
    void packagedServerSendsSignedAlertsForApiKeyCreationAndRevocation() throws Exception {
        webhookServer.resetAll();
        webhookServer.stubFor(post(urlEqualTo(WebhookTestResource.PATH)).willReturn(aResponse().withStatus(200)));

        String keyId = ApiKeys.create("reader").path("id");
        assertSignedAlert("API_KEY_CREATED", keyId);

        ApiKeys.asAdmin().when().delete("/api/v1/api-keys/" + keyId).then().statusCode(204);
        assertSignedAlert("API_KEY_REVOKED", keyId);
    }

    private void assertSignedAlert(String alert, String target) throws InterruptedException {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            Optional<LoggedRequest> found = webhookServer
                    .findAll(postRequestedFor(urlEqualTo(WebhookTestResource.PATH))).stream()
                    .filter(request -> {
                        JqValue json = JqValues.parse(request.getBodyAsString());
                        return SecurityAlertNotifier.EVENT_NAME.equals(request.getHeader("X-Ahem-Event"))
                                && alert.equals(json.getField("alert").asText())
                                && target.equals(json.getField("target").asText());
                    })
                    .findFirst();
            if (found.isPresent()) {
                String body = found.get().getBodyAsString();
                assertEquals(WebhookNotifier.sign(WebhookTestResource.SECRET, body),
                        found.get().getHeader("X-Ahem-Signature-256"));
                assertEquals(SecurityTestResource.ADMIN_USERNAME, JqValues.parse(body).getField("actorUser").asText());
                JqValue card = JqValues.parse(body).getField("attachments").getElement(0);
                assertEquals(Severity.ATTENTION.colour(), card.getField("color").asText());
                assertEquals("Who", card.getField("fields").getElement(0).getField("title").asText());
                return;
            }
            Thread.sleep(100);
        }
        fail("No " + alert + " alert arrived");
    }
}
