package dev.omatheusmesmo.ahem.application.publishing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

import dev.omatheusmesmo.ahem.application.content.PostService;
import dev.omatheusmesmo.ahem.application.content.SeriesService;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionService;
import dev.omatheusmesmo.ahem.application.port.PublicationClaimRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Composition;
import dev.omatheusmesmo.ahem.domain.CompositionTarget;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.FakePublisher;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(PublicationApprovalBypassTest.UnapprovedAllowedProfile.class)
class PublicationApprovalBypassTest {

    private static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");

    @Inject
    PublicationDispatcher dispatcher;

    @Inject
    PublicationStepExecutor executor;

    @Inject
    PublicationClaimRepository claims;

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

    @Inject
    SeriesService series;

    @Inject
    PostService posts;

    @Inject
    CompositionService compositions;

    private UUID xAccountId;
    private UUID linkedInAccountId;
    private UUID instagramAccountId;

    @BeforeEach
    void setUp() {
        fakePublisher.reset();
        clock.fix(T0);
        xAccountId = insertAccount(Network.X);
        linkedInAccountId = insertAccount(Network.LINKEDIN);
        instagramAccountId = insertAccount(Network.INSTAGRAM);
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        fakePublisher.reset();
        deleteAccount(xAccountId);
        deleteAccount(linkedInAccountId);
        deleteAccount(instagramAccountId);
    }

    @Test
    void approvalBypassAppliesToXOnlyAndNeverToLinkedInOrInstagram() {
        UUID xScheduled = insertScheduled(xAccountId, PublicationFormat.X_THREAD);
        UUID linkedInScheduled = insertScheduled(linkedInAccountId, PublicationFormat.LINKEDIN_DOCUMENT);
        UUID linkedInPostScheduled = insertScheduled(linkedInAccountId, PublicationFormat.LINKEDIN_POST);
        UUID instagramScheduled = insertScheduled(instagramAccountId, PublicationFormat.INSTAGRAM_CAROUSEL);

        assertEquals(1, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.PUBLISHED, publications.findByIdAcrossOwners(xScheduled).orElseThrow().status());
        assertEquals(PublicationStatus.SCHEDULED, publications.findByIdAcrossOwners(linkedInScheduled).orElseThrow().status());
        assertEquals(PublicationStatus.SCHEDULED,
                publications.findByIdAcrossOwners(linkedInPostScheduled).orElseThrow().status());
        assertEquals(PublicationStatus.SCHEDULED, publications.findByIdAcrossOwners(instagramScheduled).orElseThrow().status());
    }

    @Test
    void aClaimedScheduledPublicationMovedToALaterTimeIsNotSent() {
        UUID pubId = insertScheduled(xAccountId, PublicationFormat.X_THREAD);
        assertTrue(claims.claimDuePublicationsAcrossOwners(T0, true, "moved-test", T0.plusSeconds(600), 100)
                .contains(pubId));
        Publication claimed = publications.findByIdAcrossOwners(pubId).orElseThrow();
        Rows.across(() -> publications.save(claimed.scheduledFor(T0.plus(Duration.ofHours(1)), T0)));

        executor.execute(pubId, "moved-test");

        assertTrue(fakePublisher.callsFor(pubId).isEmpty());
        assertEquals(PublicationStatus.SCHEDULED, publications.findByIdAcrossOwners(pubId).orElseThrow().status());
    }

    @Test
    void composingLeavesADraftThatIsNeverPublishedByItself() {
        String slug = "bypass-" + UUID.randomUUID().toString().substring(0, 8);
        Rows.across(() -> series.create(Owners.admin(), slug, "Series", "UTC"));
        UUID postId = Rows.across(() -> posts.create(Owners.admin(), slug, 1, "p1", "Post", null)).id();
        CompositionTarget target = new CompositionTarget(xAccountId, null, T0.plusSeconds(60), false, null, null, null,
                null, null);
        Rows.across(() -> compositions.save(Owners.admin(),
                new Composition(postId, null, "Post body", false, List.of(), List.of(target), null), null));
        UUID composed = Rows.across(() -> compositions.apply(Owners.admin(), postId, false)).created().getFirst()
                .publicationId();

        clock.fix(T0.plusSeconds(120));

        assertEquals(0, dispatcher.dispatchDue());
        assertEquals(PublicationStatus.DRAFT, publications.findByIdAcrossOwners(composed).orElseThrow().status());
    }

    UUID insertAccount(Network network) {
        UUID id = UUID.randomUUID();
        Rows.across(
                () -> accounts.save(new SocialAccount(id, Owners.admin(), network, "ext-" + id, "@test-" + id, "Test Account",
                        AccountStatus.ACTIVE, T0, T0)));
        return id;
    }

    UUID insertScheduled(UUID accountId, PublicationFormat format) {
        UUID pubId = UUID.randomUUID();
        Publication scheduled = Publication.draft(pubId, Owners.admin(), null, accountId, format, false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, "Title", "Post body")), T0)
                .scheduledFor(T0, T0)
                .transitionTo(PublicationStatus.SCHEDULED, T0);
        Rows.across(() -> publications.save(scheduled));
        return pubId;
    }

    void deleteAccount(UUID accountId) {
        if (accountId == null) {
            return;
        }
        Rows.across(() -> QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from publication where account_id = :accountId")
                    .setParameter("accountId", accountId).executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :accountId")
                    .setParameter("accountId", accountId).executeUpdate();
        }));
    }

    public static final class UnapprovedAllowedProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of("ahem.approval.required", "false");
        }
    }
}
