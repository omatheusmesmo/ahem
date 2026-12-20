package dev.omatheusmesmo.ahem.adapter.out.persistence;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.ManualTaskRepository;
import dev.omatheusmesmo.ahem.domain.ManualTask;

@ApplicationScoped
class ManualTaskRepositoryAdapter implements ManualTaskRepository {

    private final PanacheManualTaskRepository tasks;
    private final EntityManager entityManager;

    ManualTaskRepositoryAdapter(PanacheManualTaskRepository tasks, EntityManager entityManager) {
        this.tasks = tasks;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public ManualTask openIfAbsent(ManualTask task) {
        entityManager.createNativeQuery("""
                insert into manual_task (id, publication_id, kind, title, instructions, link, status, created_at)
                values (:id, :publicationId, :kind, :title, :instructions, :link, :status, :createdAt)
                on conflict (publication_id, kind) do nothing
                """)
                .setParameter("id", task.id())
                .setParameter("publicationId", task.publicationId())
                .setParameter("kind", task.kind())
                .setParameter("title", task.title())
                .setParameter("instructions", task.instructions())
                .setParameter("link", task.link())
                .setParameter("status", task.status().name())
                .setParameter("createdAt", task.createdAt())
                .executeUpdate();
        return tasks.find("publicationId = ?1 and kind = ?2", task.publicationId(), task.kind())
                .firstResultOptional()
                .map(ManualTaskRepositoryAdapter::toDomain)
                .orElseThrow(() -> new IllegalStateException("Manual task could not be opened"));
    }

    private static ManualTask toDomain(ManualTaskEntity entity) {
        return new ManualTask(entity.id, entity.publicationId, entity.kind, entity.title, entity.instructions,
                entity.link, entity.status, entity.createdAt, entity.completedAt);
    }
}
