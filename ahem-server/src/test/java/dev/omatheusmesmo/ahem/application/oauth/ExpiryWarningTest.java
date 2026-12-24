package dev.omatheusmesmo.ahem.application.oauth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;

import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.InjectWebhookServer;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.WebhookTestResource;
import io.hyperfoil.tools.jjq.value.JqValue;
import io.hyperfoil.tools.jjq.value.JqValues;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@QuarkusTestResource(WebhookTestResource.class)
class ExpiryWarningTest {

    @InjectWebhookServer
    WireMockServer webhookServer;

    @Inject
    ExpiryWarningService warnings;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    AccountService accountService;

    private final List<UUID> createdAccounts = new ArrayList<>();

    @BeforeEach
    void acceptWebhooks() {
        webhookServer.resetAll();
        webhookServer.stubFor(post(urlEqualTo(WebhookTestResource.PATH)).willReturn(aResponse().withStatus(200)));
    }

    @AfterEach
    void cleanAccounts() {
        createdAccounts.forEach(id -> Rows.across(() -> accountService.delete(Owners.admin(), id)));
        createdAccounts.clear();
    }

    @Test
    void eachExpiryThatNeedsTheUserIsAnnouncedOnce() {
        UUID account = linkedInAccount(Duration.ofDays(3));

        warnings.warnOfExpiringConnections();
        warnings.warnOfExpiringConnections();

        List<String> sent = warningsFor(account);
        assertEquals(1, sent.size());
        assertTrue(sent.getFirst().contains("\"event\":\"account.connection_expiring\""), sent.getFirst());
        JqValue json = JqValues.parse(sent.getFirst());
        assertTrue(json.getField("text").asText().startsWith("The connection to LinkedIn expires on "),
                sent.getFirst());
        assertFalse(json.getField("text").asText().contains("@warned"), sent.getFirst());
        JqValue handle = json.getField("attachments").getElement(0).getField("fields").getElement(0);
        assertEquals("`@warned`", handle.getField("value").asText());

        Rows.across(() -> vault.store(account, CredentialKind.ACCESS_TOKEN, Secret.of("li-renewed"),
                Instant.now().plus(Duration.ofDays(4))));
        warnings.warnOfExpiringConnections();

        assertEquals(2, warningsFor(account).size());
    }

    @Test
    void aConnectionThatEndsLaterIsNotAnnounced() {
        UUID account = linkedInAccount(Duration.ofDays(30));

        warnings.warnOfExpiringConnections();

        assertEquals(List.of(), warningsFor(account));
    }

    private UUID linkedInAccount(Duration lifetime) {
        Instant now = Instant.now();
        SocialAccount account = new SocialAccount(UUID.randomUUID(), Owners.admin(), Network.LINKEDIN,
                "urn:li:person:warn-" + UUID.randomUUID(), "@warned", "Warned", AccountStatus.ACTIVE, now, now);
        UUID id = Rows.across(() -> accounts.save(account)).id();
        createdAccounts.add(id);
        Rows.across(() -> vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of("li-access"), now.plus(lifetime)));
        return id;
    }

    private List<String> warningsFor(UUID account) {
        return webhookServer.findAll(postRequestedFor(urlEqualTo(WebhookTestResource.PATH))).stream()
                .map(LoggedRequest::getBodyAsString)
                .filter(body -> body.contains(account.toString()))
                .toList();
    }
}
