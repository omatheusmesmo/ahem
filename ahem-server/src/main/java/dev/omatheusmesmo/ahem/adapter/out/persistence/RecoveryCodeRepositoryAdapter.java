package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.RecoveryCodeRepository;
import dev.omatheusmesmo.ahem.domain.RecoveryCode;

@ApplicationScoped
class RecoveryCodeRepositoryAdapter implements RecoveryCodeRepository {

    private final PanacheRecoveryCodeRepository codes;

    RecoveryCodeRepositoryAdapter(PanacheRecoveryCodeRepository codes) {
        this.codes = codes;
    }

    @Override
    @Transactional
    public RecoveryCode save(RecoveryCode code) {
        RecoveryCodeEntity entity = codes.findById(code.id());
        if (entity == null) {
            entity = new RecoveryCodeEntity();
            entity.id = code.id();
            entity.userId = code.userId();
            entity.createdAt = code.createdAt();
        }
        entity.codeHash = code.codeHash();
        entity.usedAt = code.usedAt();
        codes.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public List<RecoveryCode> findUnusedByUserId(UUID userId) {
        return codes.find("userId = ?1 and usedAt is null", userId).stream()
                .map(RecoveryCodeRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public void deleteByUserId(UUID userId) {
        codes.delete("userId", userId);
    }

    private static RecoveryCode toDomain(RecoveryCodeEntity entity) {
        return new RecoveryCode(entity.id, entity.userId, entity.codeHash, entity.usedAt, entity.createdAt);
    }
}
