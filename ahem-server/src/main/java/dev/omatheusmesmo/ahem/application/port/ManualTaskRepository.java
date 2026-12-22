package dev.omatheusmesmo.ahem.application.port;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.ManualTaskStatus;

public interface ManualTaskRepository {

    ManualTask openIfAbsent(UUID ownerId, ManualTask task);

    Optional<ManualTask> findById(UUID ownerId, UUID id);

    Optional<ManualTask> findByPublicationAndKind(UUID ownerId, UUID publicationId, String kind);

    ManualTask save(UUID ownerId, ManualTask task);

    List<ManualTask> list(UUID ownerId, ManualTaskStatus status, String seriesSlug, PageRequest page);

    List<ManualTask> findOpenByPublicationIds(UUID ownerId, Collection<UUID> publicationIds);

    long countOpen(UUID ownerId);
}
