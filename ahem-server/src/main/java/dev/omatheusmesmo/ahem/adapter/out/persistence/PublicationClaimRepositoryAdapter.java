package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.LockdownRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationClaimRepository;
import dev.omatheusmesmo.ahem.application.publishing.PublishingCapsConfig;
import dev.omatheusmesmo.ahem.application.publishing.SchedulerConfig;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.Lockdown;

@ApplicationScoped
class PublicationClaimRepositoryAdapter implements PublicationClaimRepository {

    private static final String DUE = """
            (p.locked_until is null or p.locked_until <= :now)
              and exists (select 1 from app_user u where u.id = p.owner_user_id and u.status = 'ACTIVE')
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
            """;

    private static final String CLAIM_SQL = """
            with due as (
                select p.id, p.owner_user_id as owner_id, p.scheduled_at, p.created_at, a.network, a.external_id,
                       coalesce(t.served, 0) as served
                from publication p
                join social_account a on a.id = p.account_id
                left join dispatch_turn t on t.owner_user_id = p.owner_user_id
                where %1$s
            ),
            per_channel as (
                select due.*, row_number() over (
                    partition by network, external_id
                    order by served, owner_id, scheduled_at nulls last, created_at, id) as channel_rank
                from due
            ),
            turns as (
                select id, owner_id, served, row_number() over (
                    partition by owner_id order by scheduled_at nulls last, created_at, id) as turn
                from per_channel
                where channel_rank = 1
            )
            select p.id
            from turns
            join publication p on p.id = turns.id
            join social_account a on a.id = p.account_id
            join social_account channel on channel.id = (
                select s.id
                from social_account s
                where s.network = a.network and s.external_id = a.external_id
                order by s.id
                limit 1
            )
            where turns.turn <= :perOwner
              and %1$s
            order by turns.turn, turns.served, turns.owner_id, p.scheduled_at nulls last, p.created_at, p.id
            for update of p, a, channel skip locked
            """.formatted(DUE);

    private static final String RECORD_TURN_SQL = """
            insert into dispatch_turn (owner_user_id, served)
            select distinct p.owner_user_id, (select coalesce(max(served), 0) + 1 from dispatch_turn)
            from publication p
            where p.id in (:ids)
            order by p.owner_user_id
            on conflict (owner_user_id) do update set served = excluded.served
            """;

    private final EntityManager entityManager;

    private final LockdownRepository lockdown;

    private final int perOwnerBatchSize;

    private final Duration gracePeriod;

    PublicationClaimRepositoryAdapter(EntityManager entityManager, LockdownRepository lockdown,
            SchedulerConfig scheduler, PublishingCapsConfig publishing) {
        this.entityManager = entityManager;
        this.lockdown = lockdown;
        this.perOwnerBatchSize = scheduler.perOwnerBatchSize();
        if (perOwnerBatchSize < 1) {
            throw new IllegalStateException(
                    "ahem.scheduler.per-owner-batch-size (AHEM_SCHEDULER_PER_OWNER_BATCH_SIZE) is " + perOwnerBatchSize
                            + ". Set it to 1 or more, or remove it to use the default.");
        }
        this.gracePeriod = publishing.gracePeriod();
        if (gracePeriod.isNegative()) {
            throw new IllegalStateException(
                    "ahem.publishing.grace-period (AHEM_PUBLISHING_GRACE_PERIOD) is " + gracePeriod
                            + ". Set it to zero or more, or remove it to use the default.");
        }
    }

    @AcrossOwners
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
                .setParameter("perOwner", perOwnerBatchSize)
                .setMaxResults(limit)
                .getResultList();
        if (rows.isEmpty()) {
            return List.of();
        }
        List<UUID> claimed = rows.stream().map(PublicationClaimRepositoryAdapter::asUuid).toList();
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
        entityManager.createNativeQuery(RECORD_TURN_SQL)
                .setParameter("ids", claimed)
                .executeUpdate();
        return claimed;
    }

    @AcrossOwners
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

    @AcrossOwners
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

    @AcrossOwners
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

    @AcrossOwners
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
