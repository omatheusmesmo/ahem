package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.ManualTaskRepository;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.ManualTaskStatus;
import io.quarkus.panache.common.Sort;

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
    public ManualTask openIfAbsent(UUID ownerId, ManualTask task) {
        entityManager.createNativeQuery("""
                insert into manual_task (id, owner_user_id, publication_id, kind, title, instructions, link, status, created_at)
                values (:id, :ownerId, :publicationId, :kind, :title, :instructions, :link, :status, :createdAt)
                on conflict (publication_id, kind) do nothing
                """)
                .setParameter("id", task.id())
                .setParameter("ownerId", ownerId)
                .setParameter("publicationId", task.publicationId())
                .setParameter("kind", task.kind())
                .setParameter("title", task.title())
                .setParameter("instructions", task.instructions())
                .setParameter("link", task.link())
                .setParameter("status", task.status().name())
                .setParameter("createdAt", task.createdAt())
                .executeUpdate();
        return tasks.find("publicationId = ?1 and kind = ?2 and ownerUserId = ?3", task.publicationId(), task.kind(),
                ownerId)
                .firstResultOptional()
                .map(ManualTaskRepositoryAdapter::toDomain)
                .orElseThrow(() -> new IllegalStateException("Manual task could not be opened"));
    }

    @Override
    @Transactional
    public Optional<ManualTask> findById(UUID ownerId, UUID id) {
        return tasks.find("id = ?1 and ownerUserId = ?2", id, ownerId).firstResultOptional()
                .map(ManualTaskRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<ManualTask> findByPublicationAndKind(UUID ownerId, UUID publicationId, String kind) {
        return tasks.find("publicationId = ?1 and kind = ?2 and ownerUserId = ?3", publicationId, kind, ownerId)
                .firstResultOptional()
                .map(ManualTaskRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public ManualTask save(UUID ownerId, ManualTask task) {
        ManualTaskEntity entity = tasks.findById(task.id());
        if (entity == null) {
            entity = new ManualTaskEntity();
            entity.id = task.id();
            entity.ownerUserId = ownerId;
            entity.createdAt = task.createdAt();
        } else if (!entity.ownerUserId.equals(ownerId)) {
            throw new IllegalStateException("Manual task " + task.id() + " belongs to another user");
        }
        entity.publicationId = task.publicationId();
        entity.kind = task.kind();
        entity.title = task.title();
        entity.instructions = task.instructions();
        entity.link = task.link();
        entity.status = task.status();
        entity.completedAt = task.completedAt();
        tasks.persistAndFlush(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public List<ManualTask> list(UUID ownerId, ManualTaskStatus status, String seriesSlug, PageRequest page) {
        StringBuilder jpql = new StringBuilder("select t from ManualTaskEntity t");
        List<String> where = new ArrayList<>();
        Map<String, Object> params = new HashMap<>();
        where.add("t.ownerUserId = :owner");
        params.put("owner", ownerId);
        if (seriesSlug != null && !seriesSlug.isBlank()) {
            jpql.append(" join PublicationEntity p on p.id = t.publicationId");
            jpql.append(" join PostEntity post on post.id = p.postId");
            jpql.append(" join SeriesEntity s on s.id = post.seriesId");
            where.add("s.slug = :seriesSlug and s.ownerUserId = t.ownerUserId");
            params.put("seriesSlug", seriesSlug.strip());
        }
        if (status != null) {
            where.add("t.status = :status");
            params.put("status", status);
        }
        if (!where.isEmpty()) {
            jpql.append(" where ").append(String.join(" and ", where));
        }
        jpql.append(" order by t.createdAt asc, t.id asc");

        TypedQuery<ManualTaskEntity> query = entityManager.createQuery(jpql.toString(), ManualTaskEntity.class);
        params.forEach(query::setParameter);
        query.setFirstResult(page.page() * page.size());
        query.setMaxResults(page.size());
        return query.getResultList().stream().map(ManualTaskRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public List<ManualTask> findOpenByPublicationIds(UUID ownerId, Collection<UUID> publicationIds) {
        if (publicationIds == null || publicationIds.isEmpty()) {
            return List.of();
        }
        return tasks.find("publicationId in ?1 and status = ?2 and ownerUserId = ?3", Sort.by("createdAt").and("id"),
                publicationIds, ManualTaskStatus.OPEN, ownerId)
                .stream()
                .map(ManualTaskRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public long countOpen(UUID ownerId) {
        return tasks.count("status = ?1 and ownerUserId = ?2", ManualTaskStatus.OPEN, ownerId);
    }

    private static ManualTask toDomain(ManualTaskEntity entity) {
        return new ManualTask(entity.id, entity.publicationId, entity.kind, entity.title, entity.instructions,
                entity.link, entity.status, entity.createdAt, entity.completedAt);
    }
}
