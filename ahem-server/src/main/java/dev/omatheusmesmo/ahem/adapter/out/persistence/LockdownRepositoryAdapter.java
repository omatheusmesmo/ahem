package dev.omatheusmesmo.ahem.adapter.out.persistence;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.application.port.LockdownRepository;
import dev.omatheusmesmo.ahem.domain.Lockdown;

@ApplicationScoped
class LockdownRepositoryAdapter implements LockdownRepository {

    private final EntityManager entityManager;

    LockdownRepositoryAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public Lockdown read() {
        return toDomain(entityManager.find(LockdownEntity.class, LockdownEntity.SINGLE_ROW));
    }

    @Override
    @Transactional(TxType.MANDATORY)
    public Lockdown readShared() {
        return toDomain(locked(LockModeType.PESSIMISTIC_READ));
    }

    @Override
    @Transactional(TxType.MANDATORY)
    public Lockdown readForUpdate() {
        return toDomain(locked(LockModeType.PESSIMISTIC_WRITE));
    }

    @Override
    @Transactional(TxType.MANDATORY)
    public void save(Lockdown lockdown) {
        LockdownEntity entity = entityManager.find(LockdownEntity.class, LockdownEntity.SINGLE_ROW);
        entity.active = lockdown.active();
        entity.enteredAt = lockdown.enteredAt();
        entity.enteredBy = lockdown.enteredBy();
        entity.liftedAt = lockdown.liftedAt();
        entity.liftedBy = lockdown.liftedBy();
    }

    private LockdownEntity locked(LockModeType mode) {
        return entityManager.find(LockdownEntity.class, LockdownEntity.SINGLE_ROW, mode);
    }

    private static Lockdown toDomain(LockdownEntity entity) {
        return new Lockdown(entity.active, entity.enteredAt, entity.enteredBy, entity.liftedAt, entity.liftedBy);
    }
}
