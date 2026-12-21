package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.MetricSnapshot;
import dev.omatheusmesmo.ahem.domain.Network;

public interface MetricSnapshotRepository {

    MetricSnapshot save(MetricSnapshot snapshot);

    List<MetricSnapshot> findByPublication(UUID publicationId);

    List<MetricSnapshot> findByPublications(Collection<UUID> publicationIds);

    /**
     * Deletes API-collected and unavailable snapshots belonging to publications of {@code accountId}
     * while preserving {@code MANUAL} entries entered by the maintainer.
     */
    int deleteNonManualByAccount(UUID accountId);

    int deleteNonManualByPublication(UUID publicationId);

    List<MetricSnapshot> findStaleApiSnapshotsByNetwork(Network network, Instant cutoff, int limit);

    int markReconfirmed(Collection<UUID> snapshotIds, Instant reconfirmedAt);
}
