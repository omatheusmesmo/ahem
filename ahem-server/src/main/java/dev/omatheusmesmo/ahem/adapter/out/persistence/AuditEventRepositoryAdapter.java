package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.AuditEventRepository;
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

    private static AuditEvent toDomain(AuditEventEntity entity) {
        return new AuditEvent(
                entity.id,
                entity.at,
                entity.actor,
                entity.actorType,
                entity.action,
                entity.target,
                entity.outcome,
                entity.clientAddress);
    }
}
