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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.PublicationClaimRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublicationDispatcher;
import dev.omatheusmesmo.ahem.application.publishing.PublicationStepExecutor;
import dev.omatheusmesmo.ahem.application.web.PublicationUiService;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.Versions;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/**
 * The cancel window, seen from the network: WireMock stands in for X and the test clock moves through the window.
 */
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "x-api")
@ConnectWireMock(restClient = "x-media")
@TestProfile(PublishingGracePeriodTest.GracePeriodProfile.class)
class PublishingGracePeriodTest {

    private static final Instant T0 = Instant.parse("2026-12-19T10:00:00Z");
    private static final Duration GRACE = Duration.ofMinutes(2);
    private static final Duration JUST_INSIDE = GRACE.minusSeconds(1);
    private static final String TWEETS = "/2/tweets";
    private static final String WORKER = "grace-test";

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
    PublicationUiService views;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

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
        accountId = Rows.across(this::seedAccount);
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
        Rows.across(() -> QuarkusTransaction.requiringNew().run(() -> {
            for (String table : List.of("publication", "credential")) {
                entityManager.createNativeQuery("delete from " + table + " where account_id = :id")
                        .setParameter("id", accountId).executeUpdate();
            }
            entityManager.createNativeQuery("delete from social_account where id = :id")
                    .setParameter("id", accountId).executeUpdate();
        }));
        clock.reset();
    }

    @Test
    void publishNowReachesXOnlyAfterTheGracePeriod() {
        UUID id = save(scheduled(T0.plus(Duration.ofHours(3))));

        act(id, "publish-now");

        assertNotSent();
        clock.advance(JUST_INSIDE);
        assertNotSent();
        clock.advance(Duration.ofSeconds(1));
        assertSent(id);
    }

    @Test
    void publishNowOnAPublicationApprovedAheadWaitsToo() {
        UUID id = save(scheduled(T0.plus(Duration.ofHours(3))).transitionTo(PublicationStatus.APPROVED,
                T0.minusSeconds(3600)));

        act(id, "publish-now");

        clock.advance(JUST_INSIDE);
        assertNotSent();
        clock.advance(Duration.ofSeconds(1));
        assertSent(id);
    }

    @Test
    void retryAndALateApprovalWait() {
        UUID failed = save(scheduled(T0).transitionTo(PublicationStatus.APPROVED, T0.minusSeconds(60))
                .transitionTo(PublicationStatus.PUBLISHING, T0)
                .transitionTo(PublicationStatus.FAILED, T0));
        act(failed, "retry");
        clock.advance(JUST_INSIDE);
        assertNotSent();
        clock.advance(Duration.ofSeconds(1));
        assertSent(failed);

        UUID late = save(scheduled(clock.instant().minusSeconds(600)));
        act(late, "approve?force=true");
        clock.advance(JUST_INSIDE);
        dispatcher.dispatchDue(WORKER);
        assertEquals(PublicationStatus.APPROVED, status(late));
        clock.advance(Duration.ofSeconds(1));
        dispatcher.dispatchDue(WORKER);
        assertEquals(PublicationStatus.PUBLISHED, status(late));
    }

    @Test
    void anApprovalAGracePeriodAheadOfTheSlotIsNotDelayedAndNotAlerted() {
        UUID id = save(scheduled(T0.plus(GRACE)));
        act(id, "approve?force=true");

        clock.advance(GRACE);

        assertSent(id);
        assertEquals(0, dueAlerts(id));
    }

    @Test
    void aSlotCloserThanTheGracePeriodWaitsForTheWholeWindow() {
        UUID id = save(scheduled(T0.plusSeconds(30)));
        act(id, "approve?force=true");

        assertEquals(1, dueAlerts(id));
        clock.advance(Duration.ofSeconds(30));
        assertFalse(claims.claimDuePublicationsAcrossOwners(clock.instant(), false, WORKER, clock.instant(), 100).contains(id));
        clock.advance(JUST_INSIDE.minusSeconds(30));
        assertNotSent();
        clock.advance(Duration.ofSeconds(1));
        assertSent(id);
    }

    @Test
    void aBulkApprovalAlertsOnlyForTheSlotCloserThanTheGracePeriod() {
        UUID near = save(scheduled(T0.plusSeconds(30)));
        UUID ahead = save(scheduled(T0.plus(Duration.ofDays(1))));

        ApiKeys.asAdmin()
                .contentType("application/json")
                .body(Map.of("ids", List.of(near, ahead), "force", true, "reviewed", Versions.reviewed(near, ahead)))
                .when().post("/api/v1/publications/approve")
                .then().statusCode(200);

        assertEquals(1, dueAlerts(near));
        assertEquals(0, dueAlerts(ahead));
    }

    @Test
    void aLateApprovalInsideTheMaximumLatenessDoesNotMissItBecauseOfTheWindow() {
        UUID id = save(scheduled(T0.minus(Duration.ofHours(2)).plusSeconds(30)));
        act(id, "approve?force=true");

        clock.advance(GRACE);

        assertSent(id);
    }

    @Test
    void cancellingOrUnapprovingInsideTheWindowPreventsTheCall() {
        UUID cancelled = save(scheduled(T0.plusSeconds(3600)));
        act(cancelled, "publish-now");
        clock.advance(JUST_INSIDE);
        act(cancelled, "cancel");
        clock.advance(GRACE);
        assertNotSent();
        assertEquals(PublicationStatus.CANCELLED, status(cancelled));

        UUID unapproved = save(scheduled(clock.instant()));
        act(unapproved, "approve?force=true");
        act(unapproved, "unapprove");
        clock.advance(GRACE);
        assertNotSent();
        assertEquals(PublicationStatus.SCHEDULED, status(unapproved));
    }

    @Test
    void aClaimedPublicationWhoseWindowRestartedIsNotSent() {
        UUID id = save(scheduled(T0.plus(GRACE)).transitionTo(PublicationStatus.APPROVED, T0));
        claim(id, T0.plus(GRACE));
        clock.fix(T0.plus(GRACE));

        act(id, "publish-now");
        executor.execute(id, WORKER);

        wiremock.verify(0, anyRequestedFor(anyUrl()));
        assertEquals(PublicationStatus.APPROVED, status(id));
        assertNull(lockedBy(id));
    }

    @Test
    void cancellingAfterTheClaimAndBeforeTheRunPreventsTheCall() {
        UUID id = save(scheduled(T0.plusSeconds(3600)));
        act(id, "publish-now");
        clock.advance(GRACE);
        claim(id, clock.instant());

        act(id, "cancel");
        executor.execute(id, WORKER);

        wiremock.verify(0, anyRequestedFor(anyUrl()));
        assertEquals(PublicationStatus.CANCELLED, status(id));
    }

    @Test
    void aCancellationReadBeforeTheRunCannotOverwriteIt() {
        UUID id = save(scheduled(T0.plusSeconds(3600)));
        act(id, "publish-now");
        Publication readBeforeTheRun = Rows.across(() -> publications.findById(Owners.admin(), id)).orElseThrow();
        clock.advance(GRACE);
        assertSent(id);

        Publication cancellation = readBeforeTheRun.transitionTo(PublicationStatus.CANCELLED, clock.instant());

        assertThrows(ConcurrentUpdateException.class, () -> Rows.across(() -> publications.save(cancellation)));
        assertEquals(PublicationStatus.PUBLISHED, status(id));
    }

    @Test
    void thePageShowsTheTimeLeft() {
        UUID id = save(scheduled(T0.plusSeconds(3600)));
        act(id, "publish-now");
        clock.advance(Duration.ofSeconds(30));

        String window = Rows.across(() -> views.detail(Owners.admin(), id, Set.of("approver"))).cancelWindow();
        assertEquals("Goes out in 1 min 30 s, at 07:02:00 (America/Sao_Paulo).", window);

        clock.advance(GRACE);
        assertNull(Rows.across(() -> views.detail(Owners.admin(), id, Set.of("approver"))).cancelWindow());
    }

    private void act(UUID id, String operation) {
        String path = switch (operation) {
            case "publish-now" -> Versions.publishNowPath(id);
            case "approve?force=true" -> Versions.approvePath(id) + "&force=true";
            default -> "/api/v1/publications/" + id + "/" + operation;
        };
        ApiKeys.asAdmin()
                .when().post(path)
                .then().statusCode(200);
    }

    private void claim(UUID id, Instant now) {
        assertTrue(claims.claimDuePublicationsAcrossOwners(now, false, WORKER, now.plusSeconds(600), 100).contains(id));
    }

    private void assertNotSent() {
        dispatcher.dispatchDue(WORKER);
        wiremock.verify(0, postRequestedFor(urlPathEqualTo(TWEETS)));
    }

    private void assertSent(UUID id) {
        dispatcher.dispatchDue(WORKER);
        assertEquals(PublicationStatus.PUBLISHED, status(id));
    }

    private long dueAlerts(UUID id) {
        return Rows.across(() -> QuarkusTransaction.requiringNew().call(() -> entityManager
                .createQuery("""
                        select count(e) from AuditEventEntity e
                        where e.action = 'PUBLICATION_APPROVED_DUE' and e.target = :target
                        """, Long.class)
                .setParameter("target", id.toString())
                .getSingleResult()));
    }

    private Publication scheduled(Instant slot) {
        return Publication.draft(UUID.randomUUID(), Owners.admin(), null, accountId, PublicationFormat.X_THREAD, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Grace period")), T0)
                .scheduledFor(slot, T0)
                .transitionTo(PublicationStatus.SCHEDULED, T0);
    }

    private UUID save(Publication publication) {
        return Rows.across(() -> publications.save(publication)).id();
    }

    private PublicationStatus status(UUID id) {
        return Rows.across(() -> publications.findById(Owners.admin(), id)).orElseThrow().status();
    }

    private Object lockedBy(UUID id) {
        return Rows.across(() -> QuarkusTransaction.requiringNew().call(() -> entityManager
                .createNativeQuery("select locked_by from publication where id = :id")
                .setParameter("id", id).getSingleResult()));
    }

    private UUID seedAccount() {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, Owners.admin(), Network.X, "grace-" + id, "@grace", "Grace", AccountStatus.ACTIVE,
                T0, T0));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of("test-access-token"), T0.plus(Duration.ofHours(2)));
        vault.store(id, CredentialKind.REFRESH_TOKEN, Secret.of("refresh-token"), T0.plus(Duration.ofDays(30)));
        return id;
    }

    public static final class GracePeriodProfile extends XPublisherTest.XPublisherProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            Map<String, String> overrides = new HashMap<>(super.getConfigOverrides());
            overrides.put("ahem.publishing.grace-period", "PT2M");
            return overrides;
        }
    }
}
