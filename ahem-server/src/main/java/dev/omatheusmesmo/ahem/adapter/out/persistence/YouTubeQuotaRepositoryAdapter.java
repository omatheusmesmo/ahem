package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaBucket;
import dev.omatheusmesmo.ahem.application.port.YouTubeQuotaRepository;

@ApplicationScoped
class YouTubeQuotaRepositoryAdapter implements YouTubeQuotaRepository {

    private final EntityManager entityManager;

    YouTubeQuotaRepositoryAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public void recordUsage(UUID accountId, LocalDate quotaDate, YouTubeQuotaBucket bucket, int units, Instant now) {
        if (units <= 0) {
            return;
        }
        entityManager.createNativeQuery("""
                insert into youtube_quota_usage (id, account_id, quota_date, bucket, units_used, updated_at)
                values (:id, :accountId, :quotaDate, :bucket, :units, :now)
                on conflict (account_id, quota_date, bucket)
                do update set units_used = youtube_quota_usage.units_used + excluded.units_used,
                              updated_at = excluded.updated_at
                """)
                .setParameter("id", UUID.randomUUID())
                .setParameter("accountId", accountId)
                .setParameter("quotaDate", quotaDate)
                .setParameter("bucket", bucket.name())
                .setParameter("units", units)
                .setParameter("now", now)
                .executeUpdate();
    }

    @Override
    @Transactional
    public int usageFor(UUID accountId, LocalDate quotaDate, YouTubeQuotaBucket bucket) {
        return entityManager.createQuery("""
                select coalesce(sum(q.unitsUsed), 0) from YouTubeQuotaUsageEntity q
                where q.accountId in (
                    select other.id
                    from SocialAccountEntity other, SocialAccountEntity own
                    where own.id = :accountId
                      and other.network = own.network
                      and other.externalId = own.externalId
                )
                  and q.quotaDate = :quotaDate
                  and q.bucket = :bucket
                """, Long.class)
                .setParameter("accountId", accountId)
                .setParameter("quotaDate", quotaDate)
                .setParameter("bucket", bucket)
                .getSingleResult()
                .intValue();
    }

    @Override
    @Transactional
    public void deleteByAccount(UUID accountId) {
        entityManager.createQuery("delete from YouTubeQuotaUsageEntity q where q.accountId = :accountId")
                .setParameter("accountId", accountId)
                .executeUpdate();
    }
}
