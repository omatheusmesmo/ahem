package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.network.youtube.YouTubeQuotaBucket;
import dev.omatheusmesmo.ahem.application.port.YouTubeQuotaRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;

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

    @AcrossOwners
    @Override
    @Transactional
    public int usageForAcrossOwners(UUID accountId, LocalDate quotaDate, YouTubeQuotaBucket bucket) {
        Object units = entityManager.createNativeQuery("""
                select coalesce(sum(q.units_used), 0)
                from youtube_quota_usage q
                where q.account_id in (
                    select other.id
                    from social_account own
                    join social_account other on other.network = own.network
                        and (other.external_id = own.external_id
                            or other.external_id like
                                'gone:' || encode(sha256(convert_to(own.external_id, 'UTF8')), 'hex') || ':%')
                    where own.id = :accountId
                )
                  and q.quota_date = :quotaDate
                  and q.bucket = :bucket
                """)
                .setParameter("accountId", accountId)
                .setParameter("quotaDate", quotaDate)
                .setParameter("bucket", bucket.name())
                .getSingleResult();
        return ((Number) units).intValue();
    }
}
