package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.RecoveryCode;

public interface RecoveryCodeRepository {

    RecoveryCode save(RecoveryCode code);

    List<RecoveryCode> findUnusedByUserId(UUID userId);

    void deleteByUserId(UUID userId);
}
