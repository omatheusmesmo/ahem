package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.WebSessionRepository;
import dev.omatheusmesmo.ahem.domain.WebSession;

@ApplicationScoped
class WebSessionRepositoryAdapter implements WebSessionRepository {

    private static final String ACTIVE = """
            select s, u.username from WebSessionEntity s, AppUserEntity u
            where u.id = s.userId and u.sessionVersion = s.sessionVersion
            and s.revokedAt is null and s.expiresAt > :now
            """;
    private static final String NEWEST_FIRST = " order by s.lastSeenAt desc, s.id";

    private final PanacheWebSessionRepository sessions;
    private final EntityManager entityManager;

    WebSessionRepositoryAdapter(PanacheWebSessionRepository sessions, EntityManager entityManager) {
        this.sessions = sessions;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public void create(WebSession session) {
        WebSessionEntity entity = new WebSessionEntity();
        entity.id = session.id();
        entity.tokenHash = session.tokenHash();
        entity.userId = session.userId();
        entity.sessionVersion = session.sessionVersion();
        entity.createdAt = session.createdAt();
        entity.lastSeenAt = session.lastSeenAt();
        entity.expiresAt = session.expiresAt();
        entity.signInAddress = session.signInAddress();
        entity.lastSeenAddress = session.lastSeenAddress();
        entity.userAgent = session.userAgent();
        entity.stepUpAt = session.stepUpAt();
        entity.stepUpAddress = session.stepUpAddress();
        entity.revokedAt = session.revokedAt();
        sessions.persist(entity);
    }

    @Override
    @Transactional
    public Optional<WebSession> findById(UUID id) {
        return sessions.findByIdOptional(id).map(WebSessionRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<WebSession> findByTokenHash(String tokenHash) {
        return sessions.find("tokenHash", tokenHash).firstResultOptional().map(WebSessionRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<Listed> findActive(Instant now, PageRequest page) {
        return listed(entityManager.createQuery(ACTIVE + NEWEST_FIRST, Object[].class), now, page);
    }

    @Override
    @Transactional
    public List<Listed> findActiveOfUser(UUID userId, Instant now, PageRequest page) {
        TypedQuery<Object[]> query = entityManager
                .createQuery(ACTIVE + " and s.userId = :userId" + NEWEST_FIRST, Object[].class)
                .setParameter("userId", userId);
        return listed(query, now, page);
    }

    @Override
    @Transactional
    public void touch(UUID id, Instant now, String address, Instant expiresAt, Instant notAfter) {
        sessions.update("lastSeenAt = ?1, lastSeenAddress = ?2, expiresAt = ?3 where id = ?4 and lastSeenAt <= ?5",
                now, address, expiresAt, id, notAfter);
    }

    @Override
    @Transactional
    public boolean voidStepUp(UUID id, String address) {
        return sessions.update("stepUpAt = null, stepUpAddress = null"
                + " where id = ?1 and stepUpAt is not null and stepUpAddress <> ?2", id, address) == 1;
    }

    @Override
    @Transactional
    public void recordStepUp(UUID id, Instant at, String address) {
        sessions.update("stepUpAt = ?1, stepUpAddress = ?2 where id = ?3", at, address, id);
    }

    @Override
    @Transactional
    public void changeSessionVersion(UUID id, int sessionVersion) {
        sessions.update("sessionVersion = ?1 where id = ?2", sessionVersion, id);
    }

    @Override
    @Transactional
    public boolean revoke(UUID id, Instant at) {
        return sessions.update("revokedAt = ?1 where id = ?2 and revokedAt is null", at, id) == 1;
    }

    private static List<Listed> listed(TypedQuery<Object[]> query, Instant now, PageRequest page) {
        return query.setParameter("now", now)
                .setFirstResult(Math.multiplyExact(page.page(), page.size()))
                .setMaxResults(page.size())
                .getResultList()
                .stream()
                .map(row -> new Listed(toDomain((WebSessionEntity) row[0]), (String) row[1]))
                .toList();
    }

    private static WebSession toDomain(WebSessionEntity entity) {
        return new WebSession(entity.id, entity.tokenHash, entity.userId, entity.sessionVersion, entity.createdAt,
                entity.lastSeenAt, entity.expiresAt, entity.signInAddress, entity.lastSeenAddress, entity.userAgent,
                entity.stepUpAt, entity.stepUpAddress, entity.revokedAt);
    }
}
