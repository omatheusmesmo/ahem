package dev.omatheusmesmo.ahem.application.port;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;

public interface PublicationRepository {

    /**
     * Stores the publication with its items and returns it with the new version.
     *
     * @throws ConcurrentUpdateException when the stored version is not the one this publication was read with
     */
    Publication save(Publication publication);

    Optional<Publication> findById(UUID id);

    List<Publication> findByIds(Collection<UUID> ids);

    /**
     * Publications of a post ordered by creation time.
     */
    List<Publication> findByPost(UUID postId, PageRequest page);

    SearchPage search(Filter filter, Cursor cursor, int size);

    List<Publication> findScheduledForBulkApprove(String seriesSlug, Instant from, Instant to, int limit);

    List<Publication> findScheduledBySeries(String seriesSlug, Instant from, Instant to);

    List<Publication> findPublishedBySeries(String seriesSlug);

    List<Publication> findPublishedDueForCheckpoint(int checkpointHours, Instant cutoff, int limit);

    EnumMap<PublicationStatus, Long> countByStatus();

    List<Publication> findNextScheduled(Instant from, int limit);

    /**
     * Sums {@code estimated_cost_usd} for publications on {@code network} whose {@code created_at}
     * falls in {@code [monthStart, monthEnd)} and whose status is not {@code CANCELLED}.
     */
    BigDecimal sumEstimatedCostUsdForNetworkMonth(Network network, Instant monthStart, Instant monthEnd,
            UUID excludePublicationId);

    record Filter(
            PublicationStatus status,
            Network network,
            UUID accountId,
            String seriesSlug,
            Instant from,
            Instant to) {
    }

    record Cursor(Instant createdAt, UUID id) {
    }

    record SearchPage(List<Publication> items, Cursor nextCursor) {
    }

    /**
     * Takes back the approval of every approved or scheduled publication whose time is not after {@code now} and
     * records why.
     *
     * @return how many publications changed
     */
    int holdDue(Instant now, String reason);
}
