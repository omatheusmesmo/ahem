package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.InstanceRole;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.UserAccount;
import dev.omatheusmesmo.ahem.domain.UserStatus;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class AppUserRepositoryAdapter implements AppUserRepository {

    private final PanacheAppUserRepository users;

    AppUserRepositoryAdapter(PanacheAppUserRepository users) {
        this.users = users;
    }

    @Override
    @Transactional
    public AppUser save(AppUser user) {
        AppUserEntity entity = users.findById(user.id());
        if (entity == null) {
            entity = new AppUserEntity();
            entity.id = user.id();
            entity.createdAt = user.createdAt();
        }
        entity.username = user.username();
        entity.passwordHash = user.passwordHash();
        entity.totpProvider = user.totpProvider();
        entity.totpSecretEnc = user.totpSecretEnc();
        entity.totpSecretNonce = user.totpSecretNonce();
        entity.totpKeyVersion = user.totpKeyVersion();
        entity.totpEnabled = user.totpEnabled();
        entity.totpLastStep = user.totpLastStep();
        entity.sessionVersion = user.sessionVersion();
        entity.failedAttempts = user.failedAttempts();
        entity.lockedUntil = user.lockedUntil();
        entity.updatedAt = user.updatedAt();
        UserAccount account = user.account();
        entity.displayName = account.displayName();
        entity.email = account.email();
        entity.instanceRole = account.instanceRole().name();
        entity.roleCeiling = account.roleCeiling().name();
        entity.status = account.status().name();
        entity.disabledAt = account.disabledAt();
        users.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<AppUser> findById(UUID id) {
        return users.findByIdOptional(id).map(AppUserRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional(TxType.REQUIRES_NEW)
    public int countFailedAttempt(UUID id, Instant now, int maxAttempts, Instant lockedUntil) {
        users.update("failedAttempts = case when lockedUntil <= ?1 then 1 else failedAttempts + 1 end,"
                + " lockedUntil = case when lockedUntil <= ?1 then null else lockedUntil end,"
                + " updatedAt = ?1 where id = ?2", now, id);
        int attempts = users.getEntityManager()
                .createQuery("select u.failedAttempts from AppUserEntity u where u.id = :id", Integer.class)
                .setParameter("id", id)
                .getSingleResult();
        if (attempts >= maxAttempts) {
            users.update("lockedUntil = ?1 where id = ?2", lockedUntil, id);
        }
        return attempts;
    }

    @Override
    @Transactional(TxType.MANDATORY)
    public Optional<AppUser> lockForUpdate(UUID id) {
        return lock(id, LockModeType.PESSIMISTIC_WRITE);
    }

    @Override
    @Transactional(TxType.MANDATORY)
    public Optional<AppUser> lockShared(UUID id) {
        return lock(id, LockModeType.PESSIMISTIC_READ);
    }

    private Optional<AppUser> lock(UUID id, LockModeType mode) {
        return users.find("id", id).withLock(mode).firstResultOptional().map(AppUserRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<AppUser> findByUsername(String username) {
        return users.find("username", username).firstResultOptional().map(AppUserRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public boolean isUsernameTaken(String username) {
        return users.count("lower(username) = lower(?1)", username) > 0;
    }

    @Override
    @Transactional
    public Optional<AppUser> findByEmail(String email) {
        return users.find("lower(email) = lower(?1)", email).firstResultOptional()
                .map(AppUserRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<AppUser> findBootstrapAdmin() {
        return users.find("instanceRole = ?1", Sort.ascending("createdAt").and("id"),
                InstanceRole.INSTANCE_ADMIN.name())
                .firstResultOptional()
                .map(AppUserRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<AppUser> findPage(PageRequest page) {
        return users.findAll(Sort.ascending("createdAt").and("id"))
                .page(Page.of(page.page(), page.size()))
                .stream()
                .map(AppUserRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional(TxType.MANDATORY)
    public List<AppUser> lockActiveInstanceAdmins() {
        return users.find("instanceRole = ?1 and status = ?2", Sort.ascending("id"),
                InstanceRole.INSTANCE_ADMIN.name(), UserStatus.ACTIVE.name())
                .withLock(LockModeType.PESSIMISTIC_WRITE)
                .stream()
                .map(AppUserRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public List<AppUser> findAll() {
        return users.findAll(Sort.ascending("createdAt").and("id")).stream()
                .map(AppUserRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public boolean isEmpty() {
        return users.count() == 0;
    }

    @Override
    @Transactional
    public boolean isPasskeyOnly(UUID id) {
        return users.count("id = ?1 and passkeyOnly = true", id) > 0;
    }

    @Override
    @Transactional(TxType.MANDATORY)
    public void setPasskeyOnly(UUID id, boolean passkeyOnly) {
        AppUserEntity entity = users.findById(id);
        if (entity != null) {
            entity.passkeyOnly = passkeyOnly;
        }
    }

    @Override
    @Transactional
    public void incrementAllSessionVersions(Instant now) {
        users.update("sessionVersion = sessionVersion + 1, updatedAt = ?1", now);
    }

    private static AppUser toDomain(AppUserEntity entity) {
        return new AppUser(
                entity.id,
                entity.username,
                entity.passwordHash,
                entity.totpProvider,
                entity.totpSecretEnc,
                entity.totpSecretNonce,
                entity.totpKeyVersion,
                entity.totpEnabled,
                entity.totpLastStep,
                entity.sessionVersion,
                entity.failedAttempts,
                entity.lockedUntil,
                entity.createdAt,
                entity.updatedAt,
                new UserAccount(entity.displayName, entity.email, InstanceRole.valueOf(entity.instanceRole),
                        Role.valueOf(entity.roleCeiling), UserStatus.valueOf(entity.status), entity.disabledAt));
    }
}
