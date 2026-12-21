package dev.omatheusmesmo.ahem.application.port;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.ManualTaskStatus;

public interface ManualTaskRepository {

    ManualTask openIfAbsent(ManualTask task);

    Optional<ManualTask> findById(UUID id);

    Optional<ManualTask> findByPublicationAndKind(UUID publicationId, String kind);

    ManualTask save(ManualTask task);

    List<ManualTask> list(ManualTaskStatus status, String seriesSlug, PageRequest page);

    List<ManualTask> findOpenByPublicationIds(Collection<UUID> publicationIds);

    long countOpen();
}
