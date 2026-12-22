package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.PublicationStepRepository;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.PublicationStepStatus;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class PublicationStepRepositoryAdapter implements PublicationStepRepository {

    private static final String OWNED_PUBLICATION = "publicationId in (select p.id from PublicationEntity p where p.ownerUserId = ?2)";

    private final PanachePublicationStepRepository steps;

    PublicationStepRepositoryAdapter(PanachePublicationStepRepository steps) {
        this.steps = steps;
    }

    @Override
    @Transactional
    public List<PublicationStep> findByPublication(UUID ownerId, UUID publicationId) {
        return steps.find("publicationId = ?1 and " + OWNED_PUBLICATION, Sort.by("position"), publicationId, ownerId).stream()
                .map(PublicationStepRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public PublicationStep save(PublicationStep step) {
        PublicationStepEntity entity = steps.findById(step.id());
        if (entity == null) {
            entity = new PublicationStepEntity();
            entity.id = step.id();
        }
        copy(step, entity);
        steps.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public void saveAll(List<PublicationStep> items) {
        for (PublicationStep step : items) {
            save(step);
        }
    }

    @Override
    @Transactional
    public void resetFailedSteps(UUID ownerId, UUID publicationId, Instant now) {
        List<PublicationStepEntity> failed = steps.find("publicationId = ?1 and " + OWNED_PUBLICATION
                + " and status = ?3", publicationId, ownerId, PublicationStepStatus.FAILED).list();
        for (PublicationStepEntity entity : failed) {
            entity.status = PublicationStepStatus.PENDING;
            entity.attempts = 0;
            entity.waitCount = 0;
            entity.nextAttemptAt = null;
            entity.lastError = null;
            entity.updatedAt = now;
        }
    }

    private static void copy(PublicationStep step, PublicationStepEntity entity) {
        entity.publicationId = step.publicationId();
        entity.position = step.position();
        entity.action = step.action();
        entity.status = step.status();
        entity.externalRef = step.externalRef();
        entity.state = step.state();
        entity.attempts = step.attempts();
        entity.waitCount = step.waitCount();
        entity.nextAttemptAt = step.nextAttemptAt();
        entity.lastError = step.lastError();
        entity.updatedAt = step.updatedAt();
    }

    private static PublicationStep toDomain(PublicationStepEntity entity) {
        return new PublicationStep(entity.id, entity.publicationId, entity.position, entity.action, entity.status,
                entity.externalRef, entity.state, entity.attempts, entity.waitCount, entity.nextAttemptAt,
                entity.lastError, entity.updatedAt);
    }
}
