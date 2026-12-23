package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.application.limits.LimitOverrides;
import dev.omatheusmesmo.ahem.application.port.UserLimitRepository;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;

@ApplicationScoped
class UserLimitRepositoryAdapter implements UserLimitRepository {

    private static final List<PublicationStatus> COUNTED = List.of(PublicationStatus.SCHEDULED,
            PublicationStatus.APPROVED, PublicationStatus.PUBLISHING, PublicationStatus.PUBLISHED);

    private final EntityManager entityManager;

    UserLimitRepositoryAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(TxType.MANDATORY)
    public boolean lockOwner(UUID ownerId) {
        return !entityManager
                .createNativeQuery(
                        "select id from app_user where id = :id and status <> 'DELETING' for no key update")
                .setParameter("id", ownerId)
                .getResultList()
                .isEmpty();
    }

    @Override
    @Transactional
    public Optional<LimitOverrides> find(UUID ownerId) {
        List<?> rows = entityManager
                .createNativeQuery("""
                        select media_bytes, accounts, publications_per_day
                        from user_limit
                        where owner_user_id = :owner
                        """)
                .setParameter("owner", ownerId)
                .getResultList();
        return rows.stream().findFirst().map(row -> {
            Object[] columns = (Object[]) row;
            return new LimitOverrides(
                    columns[0] == null ? null : ((Number) columns[0]).longValue(),
                    columns[1] == null ? null : ((Number) columns[1]).intValue(),
                    columns[2] == null ? null : ((Number) columns[2]).intValue());
        });
    }

    @Override
    @Transactional
    public void save(UUID ownerId, LimitOverrides overrides, Instant now) {
        entityManager.createNativeQuery("""
                insert into user_limit (owner_user_id, media_bytes, accounts, publications_per_day, updated_at)
                values (:owner, cast(:mediaBytes as bigint), cast(:accounts as integer),
                    cast(:publications as integer), :now)
                on conflict (owner_user_id) do update set media_bytes = excluded.media_bytes,
                    accounts = excluded.accounts, publications_per_day = excluded.publications_per_day,
                    updated_at = excluded.updated_at
                """)
                .setParameter("owner", ownerId)
                .setParameter("mediaBytes", overrides.mediaBytes())
                .setParameter("accounts", overrides.accounts())
                .setParameter("publications", overrides.publicationsPerDay())
                .setParameter("now", now)
                .executeUpdate();
    }

    @Override
    @Transactional
    public long mediaBytes(UUID ownerId) {
        long assets = entityManager
                .createQuery(
                        "select coalesce(sum(a.sizeBytes), 0) from MediaAssetEntity a where a.ownerUserId = :owner and a.purgedAt is null",
                        Long.class)
                .setParameter("owner", ownerId)
                .getSingleResult();
        long variants = entityManager
                .createQuery("""
                        select coalesce(sum(v.sizeBytes), 0) from MediaVariantEntity v
                        where v.id.assetId in (select a.id from MediaAssetEntity a where a.ownerUserId = :owner)
                        """, Long.class)
                .setParameter("owner", ownerId)
                .getSingleResult();
        return assets + variants;
    }

    @Override
    @Transactional
    public long connectedAccounts(UUID ownerId) {
        return entityManager.createQuery("""
                select count(a) from SocialAccountEntity a
                where a.ownerUserId = :owner and a.disconnectedAt is null
                """, Long.class)
                .setParameter("owner", ownerId)
                .getSingleResult();
    }

    @Override
    @Transactional
    public long publicationsBetween(UUID ownerId, Instant from, Instant to, UUID excludedId) {
        return entityManager.createQuery("""
                select count(p) from PublicationEntity p
                where p.ownerUserId = :owner
                  and p.status in (:counted)
                  and p.scheduledAt >= :from
                  and p.scheduledAt < :to
                  and p.id <> :excluded
                """, Long.class)
                .setParameter("owner", ownerId)
                .setParameter("counted", COUNTED)
                .setParameter("from", from)
                .setParameter("to", to)
                .setParameter("excluded", excludedId)
                .getSingleResult();
    }
}
