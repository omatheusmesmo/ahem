package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.MetricSnapshot;
import dev.omatheusmesmo.ahem.domain.Network;

public interface MetricSnapshotRepository {

    MetricSnapshot save(UUID ownerId, MetricSnapshot snapshot);

    List<MetricSnapshot> findByPublication(UUID ownerId, UUID publicationId);

    List<MetricSnapshot> findByPublications(UUID ownerId, Collection<UUID> publicationIds);

    /**
     * Deletes API-collected and unavailable snapshots belonging to publications of {@code accountId}
     * while preserving {@code MANUAL} entries entered by the maintainer.
     */
    int deleteNonManualByAccountAcrossOwners(UUID accountId);

    int deleteNonManualByPublicationAcrossOwners(UUID publicationId);

    List<MetricSnapshot> findStaleApiSnapshotsByNetworkAcrossOwners(Network network, Instant cutoff, int limit);

    int markReconfirmedAcrossOwners(Collection<UUID> snapshotIds, Instant reconfirmedAt);
}
