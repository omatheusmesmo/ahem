package dev.omatheusmesmo.ahem.domain;

import static dev.omatheusmesmo.ahem.domain.PublicationStatus.APPROVED;
import static dev.omatheusmesmo.ahem.domain.PublicationStatus.CANCELLED;
import static dev.omatheusmesmo.ahem.domain.PublicationStatus.DRAFT;
import static dev.omatheusmesmo.ahem.domain.PublicationStatus.FAILED;
import static dev.omatheusmesmo.ahem.domain.PublicationStatus.NEEDS_ATTENTION;
import static dev.omatheusmesmo.ahem.domain.PublicationStatus.PUBLISHED;
import static dev.omatheusmesmo.ahem.domain.PublicationStatus.PUBLISHING;
import static dev.omatheusmesmo.ahem.domain.PublicationStatus.SCHEDULED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class PublicationTest {

    private static final Instant CREATED = Instant.parse("2026-12-01T12:00:00Z");
    private static final Instant SLOT = Instant.parse("2026-12-20T15:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-10T09:30:00Z");

    private static final Map<PublicationStatus, Set<PublicationStatus>> ALLOWED = Map.of(
            DRAFT, EnumSet.of(SCHEDULED, CANCELLED),
            SCHEDULED, EnumSet.of(APPROVED, CANCELLED),
            APPROVED, EnumSet.of(SCHEDULED, PUBLISHING, CANCELLED),
            PUBLISHING, EnumSet.of(PUBLISHED, FAILED, NEEDS_ATTENTION),
            FAILED, EnumSet.of(APPROVED),
            PUBLISHED, EnumSet.noneOf(PublicationStatus.class),
            NEEDS_ATTENTION, EnumSet.of(APPROVED),
            CANCELLED, EnumSet.noneOf(PublicationStatus.class));

    static Stream<Arguments> allowedTransitions() {
        return transitions(true);
    }

    static Stream<Arguments> rejectedTransitions() {
        return transitions(false);
    }

    private static Stream<Arguments> transitions(boolean allowed) {
        List<Arguments> pairs = new ArrayList<>();
        for (PublicationStatus from : PublicationStatus.values()) {
            for (PublicationStatus to : PublicationStatus.values()) {
                if (ALLOWED.get(from).contains(to) == allowed) {
                    pairs.add(Arguments.of(from, to));
                }
            }
        }
        return pairs.stream();
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("allowedTransitions")
    void allowedTransitionMovesTheStatus(PublicationStatus from, PublicationStatus to) {
        Publication moved = publicationIn(from).transitionTo(to, NOW);

        assertEquals(to, moved.status());
        assertEquals(NOW, moved.updatedAt());
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("rejectedTransitions")
    void rejectedTransitionThrowsAndNamesBothStatuses(PublicationStatus from, PublicationStatus to) {
        Publication publication = publicationIn(from);

        IllegalStatusTransitionException rejected = assertThrows(IllegalStatusTransitionException.class,
                () -> publication.transitionTo(to, NOW));

        assertEquals(from, rejected.from());
        assertEquals(to, rejected.to());
    }

    @Test
    void transitionMatrixCoversEveryPairOfStatuses() {
        int statuses = PublicationStatus.values().length;

        assertEquals(statuses * statuses, allowedTransitions().count() + rejectedTransitions().count());
        assertEquals(12, allowedTransitions().count());
    }

    @Test
    void schedulingWithoutASlotIsRejected() {
        Publication draft = draft();

        DomainException rejected = assertThrows(DomainException.class, () -> draft.transitionTo(SCHEDULED, NOW));

        assertFalse(rejected instanceof IllegalStatusTransitionException);
    }

    @Test
    void approvalAndPublicationAreTimestamped() {
        Instant approvedAt = NOW.plusSeconds(60);
        Instant publishedAt = NOW.plusSeconds(120);

        Publication approved = draft().scheduledFor(SLOT, NOW).transitionTo(SCHEDULED, NOW).transitionTo(APPROVED,
                approvedAt);
        Publication published = approved.transitionTo(PUBLISHING, approvedAt).published("1890", "https://x.test/1890",
                publishedAt);

        assertEquals(approvedAt, approved.approvedAt());
        assertEquals(approvedAt, published.approvedAt());
        assertEquals(publishedAt, published.publishedAt());
        assertEquals("1890", published.externalId());
        assertEquals("https://x.test/1890", published.permalink());
    }

    @Test
    void publishingNowOrApprovingALateSlotOpensTheCancelWindow() {
        Duration grace = Duration.ofMinutes(2);
        Publication scheduled = draft().scheduledFor(SLOT, NOW).transitionTo(SCHEDULED, NOW);
        Instant early = SLOT.minus(grace);
        Instant late = SLOT.plusSeconds(60);

        Publication ahead = scheduled.transitionTo(APPROVED, early);
        assertEquals(Optional.empty(), ahead.heldUntil(grace));
        assertEquals(Optional.of(early.plus(grace)), ahead.publishNow(early).heldUntil(grace));
        assertEquals(Optional.of(late.plus(grace)), ahead.publishNow(late).heldUntil(grace));
        assertEquals(Optional.of(late.plus(grace)), scheduled.transitionTo(APPROVED, late).heldUntil(grace));
        assertEquals(Optional.of(SLOT.plus(grace)), scheduled.transitionTo(APPROVED, SLOT).heldUntil(grace));
        Instant near = SLOT.minusSeconds(1);
        assertEquals(Optional.of(near.plus(grace)), scheduled.transitionTo(APPROVED, near).heldUntil(grace));
        assertEquals(Optional.empty(), scheduled.transitionTo(APPROVED, late).heldUntil(Duration.ZERO));
        assertEquals(Optional.of(late.plus(grace)), publicationIn(PUBLISHING).failed("boom", NOW).retry(late)
                .heldUntil(grace));
    }

    @Test
    void unapprovingADuePublicationThatNeedsNoApprovalWouldSendIt() {
        Duration grace = Duration.ofMinutes(2);
        Publication approved = draft().scheduledFor(SLOT, NOW).transitionTo(SCHEDULED, NOW).transitionTo(APPROVED, NOW);

        assertTrue(approved.unapprovalWouldSend(false, grace, SLOT));
        assertFalse(approved.unapprovalWouldSend(true, grace, SLOT));
        assertFalse(approved.unapprovalWouldSend(false, Duration.ZERO, SLOT));
        assertFalse(approved.unapprovalWouldSend(false, grace, SLOT.minusSeconds(1)));
        Publication near = draft().scheduledFor(SLOT, NOW).transitionTo(SCHEDULED, NOW).transitionTo(APPROVED,
                SLOT.minusSeconds(60));
        assertTrue(near.unapprovalWouldSend(false, grace, SLOT.minusSeconds(30)));
    }

    @Test
    void retryAfterAFailureClearsTheFailureReason() {
        Publication failed = publicationIn(PUBLISHING).failed("429 from the network", NOW);

        Publication retried = failed.transitionTo(APPROVED, NOW.plusSeconds(30));

        assertEquals("429 from the network", failed.failureReason());
        assertNull(retried.failureReason());
        assertEquals(NOW.plusSeconds(30), retried.approvedAt());
    }

    @ParameterizedTest
    @MethodSource("statusesWhereContentIsFrozen")
    void aiFlagAndSlotAreFrozenOnceApproved(PublicationStatus status) {
        Publication publication = publicationIn(status);

        assertThrows(DomainException.class, () -> publication.withAiGenerated(true, NOW));
        assertThrows(DomainException.class, () -> publication.scheduledFor(SLOT.plusSeconds(3600), NOW));
    }

    static Stream<PublicationStatus> statusesWhereContentIsFrozen() {
        return EnumSet.complementOf(EnumSet.of(DRAFT, SCHEDULED)).stream();
    }

    @Test
    void aiFlagIsFalseUnlessTheAuthorSetsItAndStaysEditableWhileScheduled() {
        Publication scheduled = draft().scheduledFor(SLOT, NOW).transitionTo(SCHEDULED, NOW);

        assertFalse(scheduled.aiGenerated());
        assertTrue(scheduled.withAiGenerated(true, NOW).aiGenerated());
    }

    @Test
    void formatMustBelongToTheNetwork() {
        assertEquals(Network.X, draft().network());
        assertThrows(DomainException.class,
                () -> new Publication(UUID.randomUUID(), UUID.randomUUID(), null, UUID.randomUUID(), Network.YOUTUBE,
                        PublicationFormat.X_THREAD, DRAFT, null, null, null, null, null, null, false, null, List.of(),
                        null,
                        CREATED, CREATED));
    }

    @Test
    void twoItemsCannotShareAPosition() {
        List<PublicationItem> items = List.of(new PublicationItem(UUID.randomUUID(), 0, null, "first"),
                new PublicationItem(UUID.randomUUID(), 0, null, "second"));

        assertThrows(DomainException.class,
                () -> Publication.draft(UUID.randomUUID(), UUID.randomUUID(), null, UUID.randomUUID(),
                        PublicationFormat.X_THREAD, false, items, CREATED));
    }

    @Test
    void theCompositionFlagsSurviveTheWholeLifeCycle() {
        Publication published = draft().composedAt(3).customizedByOwner().scheduledFor(SLOT, NOW)
                .transitionTo(SCHEDULED, NOW)
                .transitionTo(APPROVED, NOW)
                .transitionTo(PUBLISHING, NOW)
                .withEstimatedCost(null, NOW)
                .recordPublishedRef("1", null, NOW)
                .published("1", null, NOW);

        assertEquals(3L, published.compositionRevision());
        assertTrue(published.customized());
        assertThrows(DomainException.class, () -> draft().customizedByOwner()
                .recomposed(PublicationFormat.X_THREAD, List.of(), null, false, null, 1, NOW));
    }

    private static Publication draft() {
        return Publication.draft(UUID.randomUUID(), UUID.randomUUID(), null, UUID.randomUUID(), PublicationFormat.X_THREAD,
                false,
                List.of(new PublicationItem(UUID.randomUUID(), 0, null, "ahem")), CREATED);
    }

    private static Publication publicationIn(PublicationStatus status) {
        Publication draft = draft();
        return new Publication(draft.id(), UUID.randomUUID(), draft.postId(), draft.accountId(), draft.network(),
                draft.format(), status,
                SLOT, null, null, null, null, null, false, null, draft.items(), 0L, CREATED, CREATED);
    }

    @Test
    void retryDoesNotApproveAPublicationThatNeverFailed() {
        Instant now = Instant.parse("2027-01-01T00:00:00Z");
        Publication scheduled = Publication
                .draft(UUID.randomUUID(), UUID.randomUUID(), null, UUID.randomUUID(), PublicationFormat.X_THREAD, false,
                        List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Text")), now)
                .scheduledFor(now.plusSeconds(3600), now)
                .transitionTo(PublicationStatus.SCHEDULED, now);

        assertThrows(IllegalStatusTransitionException.class, () -> scheduled.retry(now));
    }

}
