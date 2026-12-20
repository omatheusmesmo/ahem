package dev.omatheusmesmo.ahem.application.port;

import dev.omatheusmesmo.ahem.domain.ManualTask;

public interface ManualTaskRepository {

    ManualTask openIfAbsent(ManualTask task);
}
