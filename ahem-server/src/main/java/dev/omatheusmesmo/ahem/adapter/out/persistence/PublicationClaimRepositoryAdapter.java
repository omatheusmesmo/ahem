package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.LockdownRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationClaimRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublishingCapsConfig;
import dev.omatheusmesmo.ahem.domain.Lockdown;

@ApplicationScoped
class PublicationClaimRepositoryAdapter implements PublicationClaimRepository {

    private static final String CLAIM_SQL = """
            select p.id, a.network, a.external_id
            from publication p
            join social_account a on a.id = p.account_id
            join social_account channel on channel.id = (
                select s.id
                from social_account s
                where s.network = a.network and s.external_id = a.external_id
                order by s.id
                limit 1
            )
            where (p.locked_until is null or p.locked_until <= :now)
              and not exists (
                  select 1
                  from publication active
                  join social_account busy on busy.id = active.account_id
                  where busy.network = a.network
                    and busy.external_id = a.external_id
                    and active.id <> p.id
                    and active.locked_until > :now
              )
              and (
                  (p.status = 'APPROVED' and p.scheduled_at <= :now
                      and (:noGracePeriod = true or p.approved_at is null
                          or p.approved_at + :graceMicros * interval '1 microsecond' <= p.scheduled_at
                          or p.approved_at <= :approvedBefore))
                  or (:includeUnapproved = true and p.status = 'SCHEDULED'
                      and p.network not in ('LINKEDIN', 'INSTAGRAM') and p.scheduled_at <= :now
                      and p.scheduled_at > :liftedAt)
                  or (
                      p.status = 'PUBLISHING'
                      and exists (
                          select 1
                          from publication_step s
                          where s.publication_id = p.id
                            and s.status in ('PENDING', 'IN_PROGRESS', 'WAITING')
                            and (s.next_attempt_at is null or s.next_attempt_at <= :now)
                            and s.position = (
                                select min(s2.position)
                                from publication_step s2
                                where s2.publication_id = p.id
                                  and s2.status <> 'DONE'
                            )
                      )
                  )
              )
            order by p.scheduled_at asc nulls last, p.created_at asc
            for update of p, a, channel skip locked
            """;

    private final EntityManager entityManager;

    private final LockdownRepository lockdown;

    private final Duration gracePeriod;

    PublicationClaimRepositoryAdapter(EntityManager entityManager, LockdownRepository lockdown,
            PublishingCapsConfig publishing) {
        this.entityManager = entityManager;
        this.lockdown = lockdown;
        this.gracePeriod = publishing.gracePeriod();
        if (gracePeriod.isNegative()) {
            throw new IllegalStateException(
                    "ahem.publishing.grace-period (AHEM_PUBLISHING_GRACE_PERIOD) is " + gracePeriod
                            + ". Set it to zero or more, or remove it to use the default.");
        }
    }

    @Override
    @Transactional
    public List<UUID> claimDuePublicationsAcrossOwners(Instant now, boolean includeScheduledWithoutApproval, String workerId,
            Instant leaseUntil, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        Lockdown state = lockdown.readShared();
        if (state.active()) {
            return List.of();
        }
        List<?> rows = entityManager.createNativeQuery(CLAIM_SQL)
                .setParameter("now", now)
                .setParameter("noGracePeriod", gracePeriod.isZero())
                .setParameter("approvedBefore", now.minus(gracePeriod))
                .setParameter("graceMicros", gracePeriod.dividedBy(ChronoUnit.MICROS.getDuration()))
                .setParameter("includeUnapproved", includeScheduledWithoutApproval)
                .setParameter("liftedAt", state.liftedAt() == null ? Instant.EPOCH : state.liftedAt())
                .setMaxResults(Math.max(limit * 4, limit))
                .getResultList();

        List<UUID> claimed = new ArrayList<>();
        Set<String> claimedChannels = new HashSet<>();
        for (Object found : rows) {
            Object[] row = (Object[]) found;
            UUID publicationId = asUuid(row[0]);
            if (claimedChannels.add(row[1] + ":" + row[2])) {
                claimed.add(publicationId);
                if (claimed.size() >= limit) {
                    break;
                }
            }
        }
        if (claimed.isEmpty()) {
            return List.of();
        }
        entityManager.createNativeQuery("""
                update publication
                set locked_until = :leaseUntil,
                    locked_by = :workerId
                where id in (:ids)
                """)
                .setParameter("leaseUntil", leaseUntil)
                .setParameter("workerId", workerId)
                .setParameter("ids", claimed)
                .executeUpdate();
        return List.copyOf(claimed);
    }

    @Override
    @Transactional
    public void renewLease(UUID publicationId, String workerId, Instant leaseUntil) {
        entityManager.createNativeQuery("""
                update publication
                set locked_until = :leaseUntil,
                    locked_by = :workerId
                where id = :id
                """)
                .setParameter("leaseUntil", leaseUntil)
                .setParameter("workerId", workerId)
                .setParameter("id", publicationId)
                .executeUpdate();
    }

    @Override
    @Transactional
    public void releaseLease(UUID publicationId) {
        entityManager.createNativeQuery("""
                update publication
                set locked_until = null,
                    locked_by = null
                where id = :id
                """)
                .setParameter("id", publicationId)
                .executeUpdate();
    }

    @Override
    @Transactional
    public void releaseLease(UUID publicationId, String workerId) {
        entityManager.createNativeQuery("""
                update publication
                set locked_until = null,
                    locked_by = null
                where id = :id
                  and locked_by = :workerId
                """)
                .setParameter("id", publicationId)
                .setParameter("workerId", workerId)
                .executeUpdate();
    }

    @Override
    @Transactional
    public long countPublishedOnAccountAcrossOwners(UUID accountId, Instant since) {
        Object count = entityManager.createNativeQuery("""
                select count(*)
                from publication p
                where p.account_id in (
                    select other.id
                    from social_account own
                    join social_account other on other.network = own.network
                        and (other.external_id = own.external_id
                            or other.external_id like
                                'gone:' || encode(sha256(convert_to(own.external_id, 'UTF8')), 'hex') || ':%')
                    where own.id = :accountId
                )
                  and p.status = 'PUBLISHED'
                  and p.published_at >= :since
                """)
                .setParameter("accountId", accountId)
                .setParameter("since", since)
                .getSingleResult();
        return ((Number) count).longValue();
    }

    private static UUID asUuid(Object value) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        return UUID.fromString(value.toString());
    }
}
