package dev.omatheusmesmo.ahem.application.content.composition;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.content.PostService;
import dev.omatheusmesmo.ahem.application.content.SeriesService;
import dev.omatheusmesmo.ahem.application.port.CompositionRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Composition;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkus.test.junit.QuarkusTest;

@AcrossOwners
@QuarkusTest
class CompositionPersistenceTest {

    private static final Instant NOW = Instant.parse("2026-12-17T10:00:00Z");

    @Inject
    SeriesService series;

    @Inject
    PostService posts;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    PublicationRepository publications;

    @Inject
    CompositionRepository compositions;

    @Test
    void concurrentWritesAreReportedAsSuch() {
        UUID postId = post();
        UUID accountId = UUID.randomUUID();
        accounts.save(new SocialAccount(accountId, Owners.admin(), Network.X, "ext-" + accountId, "@" + accountId, "Account",
                AccountStatus.ACTIVE, NOW, NOW));
        Publication stored = publications.save(composed(postId, accountId));

        assertThrows(ConcurrentUpdateException.class, () -> publications.save(composed(postId, accountId)));
        publications.save(stored.customizedByOwner());
        assertThrows(ConcurrentUpdateException.class, () -> publications.save(stored));

        Composition composition = new Composition(postId, null, "Text", false, List.of(), List.of(), null);
        compositions.save(Owners.admin(), composition, NOW);
        assertThrows(ConcurrentUpdateException.class, () -> compositions.save(Owners.admin(), composition, NOW));
    }

    private UUID post() {
        String slug = "race-" + UUID.randomUUID().toString().substring(0, 8);
        series.create(Owners.admin(), slug, "Series", "UTC");
        return posts.create(Owners.admin(), slug, 1, "p1", "Post", null).id();
    }

    private static Publication composed(UUID postId, UUID accountId) {
        return Publication.draft(UUID.randomUUID(), Owners.admin(), postId, accountId, PublicationFormat.X_THREAD,
                false, List.of(new PublicationItem(UUID.randomUUID(), 0, null, "Text")), NOW).composedAt(1);
    }
}
