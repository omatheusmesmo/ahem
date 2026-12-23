package dev.omatheusmesmo.ahem.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkus.test.junit.QuarkusTest;

@AcrossOwners
@QuarkusTest
class CoreSchemaPersistenceTest {

    private static final Instant NOW = Instant.parse("2026-12-10T09:30:00Z");
    private static final Instant SLOT = Instant.parse("2026-12-20T15:00:00Z");

    @Inject
    OwnerScope ownerScope;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    SeriesRepository seriesRepository;

    @Inject
    PostRepository posts;

    @Inject
    PublicationRepository publications;

    @Test
    void seriesWithAPostAndTwoPublicationsIsReadBackThroughThePorts() {
        SocialAccount x = accounts.save(account(Network.X));
        SocialAccount youtube = accounts.save(account(Network.YOUTUBE));
        Series series = seriesRepository.save(series());
        Post post = posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "virtual-threads", "Virtual threads",
                LocalDate.of(2026, 12, 20)));
        Publication thread = publications.save(Publication.draft(UUID.randomUUID(), Owners.admin(), post.id(), x.id(),
                PublicationFormat.X_THREAD, false,
                List.of(item(1, null, "second post of the thread"), item(0, null, "first post of the thread")), NOW));
        Publication video = publications.save(Publication
                .draft(UUID.randomUUID(), Owners.admin(), post.id(), youtube.id(), PublicationFormat.YOUTUBE_SHORT, true,
                        List.of(item(0, "Virtual threads in 60 seconds", "Description with links")), NOW.plusSeconds(1))
                .scheduledFor(SLOT, NOW.plusSeconds(2)).transitionTo(PublicationStatus.SCHEDULED, NOW.plusSeconds(2)));

        assertEquals(series, seriesRepository.findBySlug(Owners.admin(), series.slug()).orElseThrow());
        assertEquals(ZoneId.of("America/Sao_Paulo"),
                seriesRepository.findById(Owners.admin(), series.id()).orElseThrow().timezone());
        assertEquals(List.of(post), posts.findBySeries(Owners.admin(), series.id(), PageRequest.first(10)));
        assertEquals(x, accounts.findByNetworkAndExternalId(Owners.admin(), Network.X, x.externalId()).orElseThrow());

        List<Publication> stored = publications.findByPost(Owners.admin(), post.id(), PageRequest.first(10));
        assertEquals(List.of(thread, video), stored);
        assertEquals(List.of("first post of the thread", "second post of the thread"),
                stored.get(0).items().stream().map(PublicationItem::text).toList());
        assertEquals(PublicationStatus.SCHEDULED, stored.get(1).status());
        assertEquals(SLOT, stored.get(1).scheduledAt());
        assertTrue(stored.get(1).aiGenerated());
        assertEquals("Virtual threads in 60 seconds", stored.get(1).items().get(0).title());
        assertEquals(0L, stored.get(0).version());
    }

    @Test
    void itemsCanBeReorderedRemovedAndAddedInOneSave() {
        SocialAccount account = accounts.save(account(Network.X));
        PublicationItem first = item(0, null, "one");
        PublicationItem second = item(1, null, "two");
        PublicationItem third = item(2, null, "three");
        Publication stored = publications.save(Publication.draft(UUID.randomUUID(), Owners.admin(), null, account.id(),
                PublicationFormat.X_THREAD, false, List.of(first, second, third), NOW));

        List<PublicationItem> edited = List.of(new PublicationItem(second.id(), 0, null, "two, now first"),
                new PublicationItem(first.id(), 1, null, "one"), item(2, null, "four"));
        Publication saved = publications.save(withItems(stored, edited));

        Publication reloaded = publications.findByIdAcrossOwners(stored.id()).orElseThrow();
        assertEquals(List.of("two, now first", "one", "four"),
                reloaded.items().stream().map(PublicationItem::text).toList());
        assertEquals(saved, reloaded);
    }

    @Test
    void postsOfASeriesArePagedInOrdinalOrder() {
        Series series = seriesRepository.save(series());
        for (int ordinal : List.of(3, 1, 2)) {
            posts.save(Owners.admin(),
                    new Post(UUID.randomUUID(), series.id(), ordinal, "post-" + ordinal, "Post " + ordinal, null));
        }

        assertEquals(List.of(1, 2),
                posts.findBySeries(Owners.admin(), series.id(), new PageRequest(0, 2)).stream().map(Post::ordinal).toList());
        assertEquals(List.of(3),
                posts.findBySeries(Owners.admin(), series.id(), new PageRequest(1, 2)).stream().map(Post::ordinal).toList());
    }

    @Test
    void twoPostsOfASeriesCannotShareAnOrdinal() {
        Series series = seriesRepository.save(series());
        posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "first", "First", null));

        assertThrows(RuntimeException.class,
                () -> posts.save(Owners.admin(), new Post(UUID.randomUUID(), series.id(), 1, "duplicate", "Duplicate", null)));

        assertEquals(List.of("first"),
                posts.findBySeries(Owners.admin(), series.id(), PageRequest.first(10)).stream().map(Post::slug).toList());
    }

    @Test
    void savingAPublicationReadBeforeAnotherUpdateIsRejected() {
        Publication stored = storedDraft();
        Publication staleCopy = publications.findByIdAcrossOwners(stored.id()).orElseThrow();

        Publication updated = publications.save(stored.withAiGenerated(true, NOW.plusSeconds(5)));

        assertEquals(1L, updated.version());
        ConcurrentUpdateException rejected = assertThrows(ConcurrentUpdateException.class,
                () -> publications.save(staleCopy.scheduledFor(SLOT, NOW.plusSeconds(6))));
        assertEquals(stored.id(), rejected.id());
        assertEquals(updated, publications.findByIdAcrossOwners(stored.id()).orElseThrow());
    }

    @Test
    void twoConcurrentUpdatesOfOnePublicationLetExactlyOneWin() throws Exception {
        Publication stored = storedDraft();
        CyclicBarrier bothReady = new CyclicBarrier(2);
        List<Callable<Publication>> updates = List.of(
                () -> saveWhenBothAreReady(bothReady, stored.withAiGenerated(true, NOW.plusSeconds(5))),
                () -> saveWhenBothAreReady(bothReady, stored.scheduledFor(SLOT, NOW.plusSeconds(6))));

        List<Publication> winners = new ArrayList<>();
        List<Throwable> failures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            for (Future<Publication> outcome : executor.invokeAll(updates)) {
                try {
                    winners.add(outcome.get());
                } catch (ExecutionException failed) {
                    failures.add(failed.getCause());
                }
            }
        }

        assertEquals(1, winners.size());
        assertEquals(1, failures.size());
        assertInstanceOf(ConcurrentUpdateException.class, failures.get(0));
        assertEquals(winners.get(0), publications.findByIdAcrossOwners(stored.id()).orElseThrow());
        assertEquals(1L, winners.get(0).version());
    }

    private Publication saveWhenBothAreReady(CyclicBarrier bothReady, Publication publication) throws Exception {
        bothReady.await();
        return ownerScope.actingAs(publication.ownerId(), () -> publications.save(publication));
    }

    private Publication storedDraft() {
        SocialAccount account = accounts.save(account(Network.X));
        return publications
                .save(Publication.draft(UUID.randomUUID(), Owners.admin(), null, account.id(), PublicationFormat.X_THREAD,
                        false, List.of(item(0, null, "ahem")), NOW));
    }

    private static Publication withItems(Publication publication, List<PublicationItem> items) {
        return new Publication(publication.id(), publication.ownerId(), publication.postId(), publication.accountId(),
                publication.network(), publication.format(), publication.status(), publication.scheduledAt(),
                publication.approvedAt(), publication.publishedAt(), publication.externalId(),
                publication.permalink(), publication.failureReason(), publication.aiGenerated(),
                publication.estimatedCostUsd(), items,
                publication.version(), publication.createdAt(), NOW.plusSeconds(10));
    }

    private static SocialAccount account(Network network) {
        String externalId = UUID.randomUUID().toString();
        return new SocialAccount(UUID.randomUUID(), Owners.admin(), network, externalId, "@ahem", "Ahem", AccountStatus.ACTIVE,
                NOW,
                NOW);
    }

    private static Series series() {
        return new Series(UUID.randomUUID(), Owners.admin(), "series-" + UUID.randomUUID(), "Java in practice",
                ZoneId.of(Series.DEFAULT_TIMEZONE));
    }

    private static PublicationItem item(int position, String title, String text) {
        return new PublicationItem(UUID.randomUUID(), position, title, text);
    }
}
