package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.domain.AppUser;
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
        users.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<AppUser> findById(UUID id) {
        return users.findByIdOptional(id).map(AppUserRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<AppUser> findByUsername(String username) {
        return users.find("username", username).firstResultOptional().map(AppUserRepositoryAdapter::toDomain);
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
                entity.updatedAt);
    }
}
