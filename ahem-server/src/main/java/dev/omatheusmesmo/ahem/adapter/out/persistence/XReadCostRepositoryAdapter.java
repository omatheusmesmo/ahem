package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.XReadCostRepository;

@ApplicationScoped
class XReadCostRepositoryAdapter implements XReadCostRepository {

    private final PanacheXReadCostRepository costs;
    private final EntityManager entityManager;

    XReadCostRepositoryAdapter(PanacheXReadCostRepository costs, EntityManager entityManager) {
        this.costs = costs;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public void record(UUID accountId, UUID publicationId, int tweetCount, BigDecimal costUsd, Instant recordedAt) {
        XReadCostEntity entity = new XReadCostEntity();
        entity.id = UUID.randomUUID();
        entity.accountId = accountId;
        entity.publicationId = publicationId;
        entity.tweetCount = tweetCount;
        entity.costUsd = costUsd;
        entity.recordedAt = recordedAt;
        costs.persistAndFlush(entity);
    }

    @Override
    @Transactional
    public BigDecimal sumCostUsd(UUID ownerId, Instant from, Instant to) {
        return entityManager.createQuery("""
                select coalesce(sum(c.costUsd), 0) from XReadCostEntity c
                where c.recordedAt >= :from
                  and c.recordedAt < :to
                  and c.accountId in (select a.id from SocialAccountEntity a where a.ownerUserId = :owner)
                """, BigDecimal.class)
                .setParameter("from", from)
                .setParameter("to", to)
                .setParameter("owner", ownerId)
                .getSingleResult();
    }
}
