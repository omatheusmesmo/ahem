package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.DeviceAuthorizationRepository;
import dev.omatheusmesmo.ahem.domain.DeviceAuthorization;
import dev.omatheusmesmo.ahem.domain.DeviceAuthorizationStatus;
import dev.omatheusmesmo.ahem.domain.Role;

@ApplicationScoped
class DeviceAuthorizationRepositoryAdapter implements DeviceAuthorizationRepository {

    private static final String ISSUE_LOCK = "select 1 from (select pg_advisory_xact_lock(hashtext('ahem.oauth-device-authorization'))) as locked";

    private final PanacheDeviceAuthorizationRepository authorizations;

    DeviceAuthorizationRepositoryAdapter(PanacheDeviceAuthorizationRepository authorizations) {
        this.authorizations = authorizations;
    }

    @Override
    @Transactional
    public DeviceAuthorization save(DeviceAuthorization authorization) {
        DeviceAuthorizationEntity entity = new DeviceAuthorizationEntity();
        entity.id = authorization.id();
        entity.deviceCodeHash = authorization.deviceCodeHash();
        entity.userCodeHash = authorization.userCodeHash();
        entity.clientId = authorization.clientId();
        entity.scope = authorization.scope();
        entity.resource = authorization.resource();
        entity.status = authorization.status().name();
        entity.ownerUserId = authorization.ownerUserId();
        entity.role = authorization.role() == null ? null : authorization.role().name();
        entity.createdAt = authorization.createdAt();
        entity.expiresAt = authorization.expiresAt();
        entity.intervalSeconds = authorization.intervalSeconds();
        entity.lastPolledAt = authorization.lastPolledAt();
        authorizations.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public long lockAndCountUnexpired(Instant now) {
        authorizations.getEntityManager().createNativeQuery(ISSUE_LOCK).getSingleResult();
        return authorizations.count("expiresAt > ?1", now);
    }

    @Override
    @Transactional
    public long countUnexpiredForClient(String clientId, Instant now) {
        return authorizations.count("clientId = ?1 and expiresAt > ?2", clientId, now);
    }

    @Override
    @Transactional
    public void deleteExpiredBefore(Instant cutoff) {
        authorizations.delete("expiresAt < ?1", cutoff);
    }

    @Override
    @Transactional
    public Optional<DeviceAuthorization> findByDeviceCodeHash(String deviceCodeHash) {
        return authorizations.find("deviceCodeHash", deviceCodeHash).firstResultOptional()
                .map(DeviceAuthorizationRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<DeviceAuthorization> findByUserCodeHash(String userCodeHash) {
        return authorizations.find("userCodeHash", userCodeHash).firstResultOptional()
                .map(DeviceAuthorizationRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public void recordPoll(UUID id, Instant polledAt, int intervalSeconds) {
        authorizations.update("lastPolledAt = ?1, intervalSeconds = ?2 where id = ?3", polledAt, intervalSeconds, id);
    }

    @Override
    @Transactional
    public boolean decide(UUID id, DeviceAuthorizationStatus decision, UUID ownerUserId, Role role) {
        return authorizations.update("status = ?1, ownerUserId = ?2, role = ?3 where id = ?4 and status = ?5",
                decision.name(), ownerUserId, role == null ? null : role.name(), id,
                DeviceAuthorizationStatus.PENDING.name()) == 1;
    }

    @Override
    @Transactional
    public boolean consume(UUID id) {
        return authorizations.update("status = ?1 where id = ?2 and status = ?3",
                DeviceAuthorizationStatus.CONSUMED.name(), id, DeviceAuthorizationStatus.APPROVED.name()) == 1;
    }

    @Override
    @Transactional
    public void denyAll() {
        authorizations.update("status = ?1 where status in (?2, ?3)", DeviceAuthorizationStatus.DENIED.name(),
                DeviceAuthorizationStatus.PENDING.name(), DeviceAuthorizationStatus.APPROVED.name());
    }

    @Override
    @Transactional
    public int denyAllForOwner(UUID ownerUserId) {
        return authorizations.update("status = ?1 where status = ?2 and ownerUserId = ?3",
                DeviceAuthorizationStatus.DENIED.name(), DeviceAuthorizationStatus.APPROVED.name(), ownerUserId);
    }

    private static DeviceAuthorization toDomain(DeviceAuthorizationEntity entity) {
        return new DeviceAuthorization(entity.id, entity.deviceCodeHash, entity.userCodeHash, entity.clientId,
                entity.scope, entity.resource, DeviceAuthorizationStatus.valueOf(entity.status), entity.ownerUserId,
                entity.role == null ? null : Role.valueOf(entity.role), entity.createdAt, entity.expiresAt,
                entity.intervalSeconds, entity.lastPolledAt);
    }
}
