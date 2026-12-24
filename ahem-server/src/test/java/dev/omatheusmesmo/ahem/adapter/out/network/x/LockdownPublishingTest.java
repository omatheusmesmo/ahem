package dev.omatheusmesmo.ahem.adapter.out.network.x;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.content.PublicationService;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.PublicationClaimRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationStepRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublicationDispatcher;
import dev.omatheusmesmo.ahem.application.publishing.PublicationStepExecutor;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.LockdownService;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/**
 * What a lock down does to publishing, seen from the network: WireMock stands in for X. The database is shared with
 * other test classes, so every test ends by putting the lock down row back to "never locked down".
 */
@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "x-api")
@ConnectWireMock(restClient = "x-media")
@TestProfile(XPublisherTest.XPublisherProfile.class)
class LockdownPublishingTest {

    private static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");
    private static final String TWEETS = "/2/tweets";

    WireMock wiremock;

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    PublicationStepExecutor executor;

    @Inject
    PublicationClaimRepository claims;

    @Inject
    PublicationRepository publications;

    @Inject
    PublicationStepRepository steps;

    @Inject
    PublicationService publicationService;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    LockdownService lockdown;

    @Inject
    AppUserService users;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private UUID accountId;

    @BeforeEach
    void setUp() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        clock.fix(T0);
        accountId = seedAccount();
        wiremock.register(post(urlEqualTo("/2/oauth2/token"))
                .withBasicAuth(OAuthTestResource.X_CLIENT_ID, OAuthTestResource.X_CLIENT_SECRET)
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"access_token":"rotated-access","expires_in":7200,
                                 "refresh_token":"rotated-refresh","refresh_token_expires_in":2592000}
                                """)));
        wiremock.register(get(urlPathMatching("/2/users/.*/tweets"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":[]}")));
        wiremock.register(post(urlPathEqualTo(TWEETS))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("{\"data\":{\"id\":\"4001\",\"text\":\"tweet\"}}")));
    }

    @AfterEach
    void restore() {
        QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("update lockdown set active = false, entered_at = null,"
                    + " entered_by = null, lifted_at = null, lifted_by = null").executeUpdate();
            entityManager.createNativeQuery("delete from publication where account_id = :id")
                    .setParameter("id", accountId).executeUpdate();
            entityManager.createNativeQuery("delete from credential where account_id = :id")
                    .setParameter("id", accountId).executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :id")
                    .setParameter("id", accountId).executeUpdate();
        });
        clock.reset();
    }

    @Test
    void nothingIsSentWhileLockedDownAndPublishNowAndRetryAreRefused() {
        UUID due = approved("Due", T0);
        UUID scheduled = save(draft("Scheduled", T0.plusSeconds(3600)));
        UUID failed = save(draft("Failed", T0).transitionTo(PublicationStatus.APPROVED, T0)
                .transitionTo(PublicationStatus.PUBLISHING, T0)
                .transitionTo(PublicationStatus.FAILED, T0));

        lockDownOverRest();

        assertEquals(0, dispatcher.dispatchDue("lockdown-test"));
        assertRefused(scheduled, "publish-now");
        assertRefused(failed, "retry");
        wiremock.verify(0, anyRequestedFor(anyUrl()));
        assertEquals(PublicationStatus.APPROVED, status(due));
        assertEquals(PublicationStatus.SCHEDULED, status(scheduled));
        assertEquals(PublicationStatus.FAILED, status(failed));
    }

    @Test
    void aPublicationClaimedBeforeTheLockDownIsNotSent() {
        UUID due = approved("Claimed", T0);
        claims.claimDuePublicationsAcrossOwners(T0, false, "lockdown-test", T0.plusSeconds(60), 100);

        lockDownOverRest();
        executor.execute(due, "lockdown-test");

        wiremock.verify(0, anyRequestedFor(anyUrl()));
        assertEquals(PublicationStatus.APPROVED, status(due));
    }

    @Test
    void afterLiftingNothingDueIsSentWithoutANewApproval() {
        UUID due = approved("Due", T0);
        UUID later = approved("Later", T0.plus(Duration.ofHours(3)));
        lockDownOverRest();
        clock.advance(Duration.ofHours(1));

        lift();

        dispatcher.dispatchDue("lockdown-test");
        wiremock.verify(0, anyRequestedFor(anyUrl()));
        Publication held = publications.findByIdAcrossOwners(due).orElseThrow();
        assertEquals(PublicationStatus.SCHEDULED, held.status());
        assertNull(held.approvedAt());
        assertEquals(LockdownService.HELD_REASON, held.failureReason());

        clock.advance(Duration.ofHours(2));
        dispatcher.dispatchDue("lockdown-test");
        assertEquals(PublicationStatus.PUBLISHED, status(later));
        assertEquals(PublicationStatus.SCHEDULED, status(due));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo(TWEETS)));

        publicationService.schedule(Owners.admin(), due, clock.instant().plusSeconds(60), null, null);
        publicationService.approve(Owners.admin(), due, true,
                publications.findByIdAcrossOwners(due).orElseThrow().version());
        clock.advance(Duration.ofSeconds(90));
        dispatcher.dispatchDue("lockdown-test");

        assertEquals(PublicationStatus.PUBLISHED, status(due));
        wiremock.verify(2, postRequestedFor(urlPathEqualTo(TWEETS)));
    }

    @Test
    void aPublicationInterruptedByTheLockDownWaitsForARetry() {
        UUID interrupted = save(draft("Interrupted", T0).transitionTo(PublicationStatus.APPROVED, T0)
                .transitionTo(PublicationStatus.PUBLISHING, T0));
        QuarkusTransaction.requiringNew().run(() -> steps.save(PublicationStep.pending(UUID.randomUUID(),
                interrupted, 0, XStepAction.createPost(0), T0)));
        lockDownOverRest();
        clock.advance(Duration.ofHours(1));

        lift();
        dispatcher.dispatchDue("lockdown-test");

        wiremock.verify(0, anyRequestedFor(anyUrl()));
        Publication held = publications.findByIdAcrossOwners(interrupted).orElseThrow();
        assertEquals(PublicationStatus.NEEDS_ATTENTION, held.status());
        assertEquals(LockdownService.INTERRUPTED_REASON, held.failureReason());
    }

    private void lockDownOverRest() {
        ApiKeys.asAdmin()
                .contentType("application/json")
                .body(Map.of("revokeApiKeys", false))
                .when().post("/api/v1/admin/lockdown")
                .then().statusCode(200)
                .body("active", equalTo(true));
    }

    private void lift() {
        AppUser admin = users.bootstrapAdmin().orElseThrow();
        lockdown.lift(admin.id(), admin.sessionVersion(), admin.username(), "127.0.0.1");
    }

    private void assertRefused(UUID id, String operation) {
        ApiKeys.asAdmin()
                .when().post("/api/v1/publications/" + id + "/" + operation + "?version=0")
                .then().statusCode(409)
                .contentType("application/problem+json")
                .body("type", equalTo("urn:ahem:problem:lockdown-active"))
                .body("title", equalTo("Lock down in effect"));
    }

    private Publication draft(String text, Instant slot) {
        return Publication.draft(UUID.randomUUID(), Owners.admin(), null, accountId, PublicationFormat.X_THREAD, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, text)), T0)
                .scheduledFor(slot, T0)
                .transitionTo(PublicationStatus.SCHEDULED, T0);
    }

    private UUID approved(String text, Instant slot) {
        return save(draft(text, slot).transitionTo(PublicationStatus.APPROVED, T0));
    }

    private UUID save(Publication publication) {
        return publications.save(publication).id();
    }

    private PublicationStatus status(UUID id) {
        return publications.findByIdAcrossOwners(id).orElseThrow().status();
    }

    private UUID seedAccount() {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, Owners.admin(), Network.X, "lockdown-" + id, "@lockdown", "Lockdown",
                AccountStatus.ACTIVE,
                T0, T0));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of("test-access-token"), T0.plus(Duration.ofHours(2)));
        vault.store(id, CredentialKind.REFRESH_TOKEN, Secret.of("refresh-token"), T0.plus(Duration.ofDays(30)));
        return id;
    }
}
