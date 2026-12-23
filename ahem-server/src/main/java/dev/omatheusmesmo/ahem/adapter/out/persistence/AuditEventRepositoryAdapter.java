package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.AuditEventRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AuditEvent;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class AuditEventRepositoryAdapter implements AuditEventRepository {

    private final PanacheAuditEventRepository events;

    AuditEventRepositoryAdapter(PanacheAuditEventRepository events) {
        this.events = events;
    }

    @Override
    @Transactional
    public AuditEvent save(AuditEvent event) {
        AuditEventEntity entity = new AuditEventEntity();
        entity.id = event.id();
        entity.at = event.at();
        entity.actor = event.actor();
        entity.actorType = event.actorType();
        entity.action = event.action();
        entity.target = event.target();
        entity.outcome = event.outcome();
        entity.clientAddress = event.clientAddress();
        entity.actorUserId = event.actorUserId();
        events.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public List<AuditEvent> findAll(PageRequest page) {
        return events.findAll(Sort.descending("at").and("id"))
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(AuditEventRepositoryAdapter::toDomain)
                .toList();
    }

    @AcrossOwners
    @Override
    @Transactional
    public Optional<String> latestAction(Set<String> actions) {
        return events.find("action in ?1", Sort.descending("at").and("id"), actions)
                .page(Page.ofSize(1))
                .firstResultOptional()
                .map(entity -> entity.action);
    }

    @AcrossOwners
    @Override
    @Transactional
    public boolean hasSuccessfulSignIn(String actor, String clientAddress, Instant since, Instant until,
            UUID excluded) {
        return events.find("action = 'LOGIN_SUCCESS' and at >= ?1 and at <= ?2 and actor = ?3"
                + " and clientAddress = ?4 and id <> ?5", since, until, actor, clientAddress, excluded)
                .page(Page.ofSize(1))
                .firstResultOptional()
                .isPresent();
    }

    @Override
    @Transactional
    public boolean hasSuccessfulAuthentication(UUID userId, String clientAddress, Instant since, Instant until,
            UUID excluded) {
        return events.find("action in ('LOGIN_SUCCESS', 'STEP_UP_VERIFIED') and outcome = 'SUCCESS'"
                + " and at >= ?1 and at <= ?2 and actorUserId = ?3 and clientAddress = ?4 and id <> ?5",
                since, until, userId, clientAddress, excluded)
                .page(Page.ofSize(1))
                .firstResultOptional()
                .isPresent();
    }

    private static AuditEvent toDomain(AuditEventEntity entity) {
        return new AuditEvent(
                entity.id,
                entity.at,
                entity.actor,
                entity.actorType,
                entity.action,
                entity.target,
                entity.outcome,
                entity.clientAddress,
                entity.actorUserId);
    }
}
