package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.RetentionRepository;
import dev.omatheusmesmo.ahem.application.retention.RetentionRule;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;

/**
 * Bounded deletes in SQL, so that no row is ever loaded. The ids are gathered with
 * {@code = any(array(...))}, which PostgreSQL evaluates once: the limit therefore holds whatever plan
 * it picks. Audit events go through {@code purge_audit_events}, because the runtime database role has no
 * {@code DELETE} on that table.
 */
@ApplicationScoped
class RetentionRepositoryAdapter implements RetentionRepository {

    private static final String AUDIT_EVENTS = "select purge_audit_events(:cutoff, :limit)";

    private static final String AUTHORIZATION_CODES = """
            delete from oauth_authorization_code where id = any(array(
                select c.id from oauth_authorization_code c where c.expires_at < :cutoff
                order by c.expires_at limit :limit))
            """;

    private static final String DEVICE_AUTHORIZATIONS = """
            delete from oauth_device_authorization where id = any(array(
                select d.id from oauth_device_authorization d where d.expires_at < :cutoff
                order by d.expires_at limit :limit))
            """;

    private static final String TOKENS = """
            delete from oauth_token where id = any(array(
                select t.id from oauth_token t where t.expires_at < :cutoff order by t.expires_at limit :limit))
            """;

    private static final String PENDING_AUTHORIZATIONS = """
            delete from oauth_pending where state = any(array(
                select p.state from oauth_pending p where p.expires_at < :cutoff order by p.expires_at limit :limit))
            """;

    private static final String REVOKED_GRANT_TOKENS = """
            delete from oauth_token where id = any(array(
                select t.id from oauth_grant g join oauth_token t on t.grant_id = g.id
                where g.revoked_at < :cutoff limit :limit))
            """;

    private static final String REVOKED_GRANTS = """
            delete from oauth_grant where id = any(array(
                select g.id from oauth_grant g where g.revoked_at < :cutoff
                and not exists (select 1 from oauth_token t where t.grant_id = g.id)
                order by g.revoked_at limit :limit))
            """;

    private static final String LAPSED_GRANTS = """
            delete from oauth_grant where id = any(array(
                select g.id from oauth_grant g where g.revoked_at is null
                and coalesce(g.last_used_at, g.created_at) < :cutoff
                and not exists (select 1 from oauth_token t where t.grant_id = g.id)
                order by coalesce(g.last_used_at, g.created_at) limit :limit))
            """;

    private static final String UNUSED_CLIENTS = """
            delete from oauth_client where id = any(array(
                select c.id from oauth_client c where c.created_at < :cutoff
                and not exists (select 1 from oauth_grant g where g.client_id = c.id)
                and not exists (select 1 from oauth_authorization_code a
                    where a.client_id = c.id and a.expires_at > :now)
                order by c.created_at limit :limit))
            """;

    private static final String INVITATIONS = """
            delete from user_invitation where id = any(array(
                select i.id from user_invitation i where i.expires_at < :cutoff order by i.expires_at limit :limit))
            """;

    private static final String WEB_SESSIONS = """
            delete from web_session where id = any(array(
                select s.id from web_session s where s.expires_at < :cutoff or s.revoked_at < :cutoff limit :limit))
            """;

    private static final String PASSKEY_CEREMONIES = """
            delete from passkey_ceremony where id = any(array(
                select c.id from passkey_ceremony c where c.expires_at < :cutoff order by c.expires_at limit :limit))
            """;

    private final EntityManager entityManager;

    RetentionRepositoryAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @AcrossOwners
    @Override
    @Transactional
    public int delete(RetentionRule rule, Instant cutoff, Instant now, int limit) {
        Query query = entityManager.createNativeQuery(statement(rule))
                .setParameter("cutoff", cutoff)
                .setParameter("limit", limit);
        if (rule == RetentionRule.UNUSED_CLIENTS) {
            query.setParameter("now", now);
        }
        if (rule == RetentionRule.AUDIT_EVENTS) {
            return ((Number) query.getSingleResult()).intValue();
        }
        return query.executeUpdate();
    }

    private static String statement(RetentionRule rule) {
        return switch (rule) {
            case AUDIT_EVENTS -> AUDIT_EVENTS;
            case AUTHORIZATION_CODES -> AUTHORIZATION_CODES;
            case DEVICE_AUTHORIZATIONS -> DEVICE_AUTHORIZATIONS;
            case TOKENS -> TOKENS;
            case PENDING_AUTHORIZATIONS -> PENDING_AUTHORIZATIONS;
            case REVOKED_GRANT_TOKENS -> REVOKED_GRANT_TOKENS;
            case REVOKED_GRANTS -> REVOKED_GRANTS;
            case LAPSED_GRANTS -> LAPSED_GRANTS;
            case UNUSED_CLIENTS -> UNUSED_CLIENTS;
            case INVITATIONS -> INVITATIONS;
            case WEB_SESSIONS -> WEB_SESSIONS;
            case PASSKEY_CEREMONIES -> PASSKEY_CEREMONIES;
        };
    }
}
