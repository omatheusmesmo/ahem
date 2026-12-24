package dev.omatheusmesmo.ahem.application.notify;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublicationDispatcher;
import dev.omatheusmesmo.ahem.application.publishing.StepResult;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.FakePublisher;
import dev.omatheusmesmo.ahem.support.InjectWebhookServer;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.WebhookTestResource;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@QuarkusTestResource(WebhookTestResource.class)
class WebhookNotifierTest {

    private static final Instant T0 = Instant.parse("2026-12-20T12:00:00Z");

    @InjectWebhookServer
    WireMockServer webhookServer;

    @Inject
    OwnerScope ownerScope;

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    PublicationRepository publications;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    FakePublisher fakePublisher;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private UUID accountId;

    @BeforeEach
    void setUp() {
        webhookServer.resetAll();
        fakePublisher.reset();
        clock.fix(T0);
        accountId = UUID.randomUUID();
        ownerScope
                .actingAs(Owners.admin(),
                        () -> accounts.save(new SocialAccount(accountId, Owners.admin(), Network.X, "ext-" + accountId,
                                "@hook-" + accountId,
                                "Webhook Account", AccountStatus.ACTIVE, T0, T0)));
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        fakePublisher.reset();
        if (accountId != null) {
            ownerScope.actingAs(Owners.admin(), () -> {
                QuarkusTransaction.requiringNew().run(() -> {
                    entityManager.createNativeQuery("delete from publication where account_id = :accountId")
                            .setParameter("accountId", accountId).executeUpdate();
                    entityManager.createNativeQuery("delete from social_account where id = :accountId")
                            .setParameter("accountId", accountId).executeUpdate();
                });
                return null;
            });
        }
    }

    @Test
    void publishedTransitionDeliversSignedJsonPayload() {
        webhookServer.stubFor(post(urlEqualTo(WebhookTestResource.PATH)).willReturn(aResponse().withStatus(200)));
        UUID pubId = insertApproved(accountId);

        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());

        List<LoggedRequest> requests = publicationWebhooks();
        assertEquals(1, requests.size());
        LoggedRequest request = requests.getFirst();
        String body = request.getBodyAsString();
        String expectedSignature = WebhookNotifier.sign(WebhookTestResource.SECRET, body);
        assertEquals(expectedSignature, request.getHeader("X-Ahem-Signature-256"));
        assertEquals(WebhookNotifier.EVENT_NAME, request.getHeader("X-Ahem-Event"));

        JqValue json = JqValues.parse(body);
        assertEquals(pubId.toString(), json.getField("publicationId").asText());
        assertEquals("PUBLISHED", json.getField("status").asText());
        assertEquals("X", json.getField("network").asText());
        assertNotNull(json.getField("permalink").asText());
        assertEquals("Published to X", json.getField("text").asText());
        JqValue card = json.getField("attachments").getElement(0);
        assertEquals(Severity.GOOD.colour(), card.getField("color").asText());
        assertEquals("Network", card.getField("fields").getElement(0).getField("title").asText());
        JqValue post = card.getField("fields").getElement(1);
        assertEquals("Post", post.getField("title").asText());
        assertEquals(json.getField("permalink").asText(), post.getField("value").asText());
    }

    @Test
    void failingWebhookDoesNotChangePublicationOutcome() {
        webhookServer.stubFor(post(urlEqualTo(WebhookTestResource.PATH)).willReturn(aResponse().withStatus(500)));
        UUID pubId = insertApproved(accountId);

        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());

        UUID attentionId = insertApproved(accountId);
        fakePublisher.scriptFor(attentionId).failStepAlways(0, new StepResult.NeedsAttention("Token expired"));
        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.NEEDS_ATTENTION, publications.findByIdAcrossOwners(attentionId).orElseThrow().status());

        List<LoggedRequest> requests = publicationWebhooks();
        assertEquals(2, requests.size());
        assertTrue(requests.stream().anyMatch(req -> req.getBodyAsString().contains("NEEDS_ATTENTION")));
    }

    private List<LoggedRequest> publicationWebhooks() {
        return webhookServer.findAll(postRequestedFor(urlEqualTo(WebhookTestResource.PATH))
                .withHeader("X-Ahem-Event", equalTo(WebhookNotifier.EVENT_NAME)));
    }

    private UUID insertApproved(UUID ownerAccountId) {
        UUID pubId = UUID.randomUUID();
        Publication pub = Publication.draft(pubId, Owners.admin(), null, ownerAccountId, PublicationFormat.X_THREAD, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Webhook body")), T0)
                .scheduledFor(T0, T0)
                .transitionTo(PublicationStatus.SCHEDULED, T0)
                .transitionTo(PublicationStatus.APPROVED, T0);
        ownerScope.actingAs(Owners.admin(), () -> publications.save(pub));
        return pubId;
    }
}
