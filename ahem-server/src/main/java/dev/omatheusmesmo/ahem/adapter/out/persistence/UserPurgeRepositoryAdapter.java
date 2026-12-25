package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.UserPurgeRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;

@ApplicationScoped
class UserPurgeRepositoryAdapter implements UserPurgeRepository {

    private static final String DETACH_SPEND = """
            update x_read_cost set account_id = null, publication_id = null
            where account_id in (select id from social_account where owner_user_id = :owner)
               or publication_id in (select id from publication where owner_user_id = :owner)
            """;

    private static final List<String> OWNED_ROWS = List.of(
            DETACH_SPEND,
            "delete from kit_import_link where series_id in (select id from series where owner_user_id = :owner)",
            "delete from manual_task where owner_user_id = :owner",
            "delete from metric_snapshot where owner_user_id = :owner",
            "delete from publication where owner_user_id = :owner",
            "delete from post where series_id in (select id from series where owner_user_id = :owner)",
            "delete from series where owner_user_id = :owner",
            "delete from media_asset where owner_user_id = :owner",
            "delete from oauth_pending where owner_user_id = :owner",
            "delete from social_account where owner_user_id = :owner",
            "delete from user_network_app where owner_user_id = :owner",
            """
                    delete from user_invitation
                    where created_by = :owner or accepted_user_id = :owner
                       or lower(email) = (select lower(email) from app_user where id = :owner)
                    """,
            "delete from oauth_authorization_code where owner_user_id = :owner",
            "delete from oauth_device_authorization where owner_user_id = :owner",
            "delete from oauth_grant where owner_user_id = :owner",
            "delete from api_key where owner_user_id = :owner",
            "delete from app_user where id = :owner");

    private final EntityManager entityManager;

    UserPurgeRepositoryAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @AcrossOwners
    @Override
    @Transactional
    public int cancelQueuedPublications(UUID userId, Instant now) {
        return entityManager.createNativeQuery("""
                update publication
                set status = 'CANCELLED', version = version + 1, updated_at = :now
                where owner_user_id = :owner and status in ('SCHEDULED', 'APPROVED')
                """)
                .setParameter("now", now)
                .setParameter("owner", userId)
                .executeUpdate();
    }

    @AcrossOwners
    @Override
    @Transactional
    public void dropPendingAuthorizations(UUID userId) {
        entityManager.createNativeQuery("delete from oauth_pending where owner_user_id = :owner")
                .setParameter("owner", userId)
                .executeUpdate();
    }

    @Override
    @Transactional
    public Optional<Instant> deletionRequestedAt(UUID userId) {
        return entityManager
                .createQuery("select u.disabledAt from AppUserEntity u where u.id = :owner and u.status = 'DELETING'",
                        Instant.class)
                .setParameter("owner", userId)
                .getResultStream()
                .findFirst();
    }

    @AcrossOwners
    @Override
    @Transactional
    public void detachRecordedSpend(UUID userId) {
        entityManager.createNativeQuery(DETACH_SPEND).setParameter("owner", userId).executeUpdate();
    }

    @AcrossOwners
    @Override
    @Transactional
    public void handOverQuotaUsage(UUID userId) {
        entityManager.createNativeQuery("""
                with moved as (
                    delete from youtube_quota_usage u
                    using social_account mine
                    where mine.id = u.account_id and mine.owner_user_id = :owner
                      and exists (
                          select 1 from social_account other
                          where other.owner_user_id <> :owner and other.network = mine.network
                            and (mine.external_id = other.external_id
                                or mine.external_id like
                                    'gone:' || encode(sha256(convert_to(other.external_id, 'UTF8')), 'hex') || ':%'))
                    returning u.quota_date, u.bucket, u.units_used, u.updated_at, mine.network, mine.external_id
                )
                insert into youtube_quota_usage (id, account_id, quota_date, bucket, units_used, updated_at)
                select gen_random_uuid(), heir.id, moved.quota_date, moved.bucket, sum(moved.units_used),
                       max(moved.updated_at)
                from moved
                cross join lateral (
                    select other.id from social_account other
                    where other.owner_user_id <> :owner and other.network = moved.network
                      and (moved.external_id = other.external_id
                          or moved.external_id like
                              'gone:' || encode(sha256(convert_to(other.external_id, 'UTF8')), 'hex') || ':%')
                    order by other.id
                    limit 1
                ) heir
                group by heir.id, moved.quota_date, moved.bucket
                on conflict (account_id, quota_date, bucket)
                do update set units_used = youtube_quota_usage.units_used + excluded.units_used,
                              updated_at = excluded.updated_at
                """)
                .setParameter("owner", userId)
                .executeUpdate();
    }

    @Override
    @Transactional
    public boolean hasPublicationInFlight(UUID userId, Instant now) {
        Number held = (Number) entityManager.createNativeQuery("""
                select count(*) from publication where owner_user_id = :owner and locked_until > :now
                """)
                .setParameter("owner", userId)
                .setParameter("now", now)
                .getSingleResult();
        return held.longValue() > 0;
    }

    @AcrossOwners
    @Override
    @Transactional
    public List<UUID> usersBeingDeleted(int limit) {
        return entityManager
                .createQuery("select u.id from AppUserEntity u where u.status = 'DELETING' order by u.id", UUID.class)
                .setMaxResults(limit)
                .getResultList();
    }

    @AcrossOwners
    @Override
    @Transactional
    public List<String> unsharedMediaOutsideOwnDirectory(UUID userId) {
        List<?> paths = entityManager.createNativeQuery("""
                select mine.storage_path
                from (
                    select storage_path from media_asset where owner_user_id = :owner
                    union
                    select v.storage_path
                    from media_variant v join media_asset a on a.id = v.asset_id
                    where a.owner_user_id = :owner
                ) mine
                where mine.storage_path not like :ownDirectory
                  and not exists (
                      select 1 from media_asset other
                      where other.storage_path = mine.storage_path and other.owner_user_id <> :owner)
                  and not exists (
                      select 1
                      from media_variant other join media_asset a on a.id = other.asset_id
                      where other.storage_path = mine.storage_path and a.owner_user_id <> :owner)
                """)
                .setParameter("owner", userId)
                .setParameter("ownDirectory", userId + "/%")
                .getResultList();
        return paths.stream().map(String.class::cast).toList();
    }

    @AcrossOwners
    @Override
    @Transactional
    public boolean purge(UUID userId) {
        boolean deleting = !entityManager
                .createNativeQuery("select id from app_user where id = :owner and status = 'DELETING' for update")
                .setParameter("owner", userId)
                .getResultList()
                .isEmpty();
        if (!deleting) {
            return false;
        }
        for (String statement : OWNED_ROWS) {
            entityManager.createNativeQuery(statement).setParameter("owner", userId).executeUpdate();
        }
        return true;
    }
}
