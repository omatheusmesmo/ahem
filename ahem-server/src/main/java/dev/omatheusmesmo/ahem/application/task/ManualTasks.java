package dev.omatheusmesmo.ahem.application.task;

import java.time.Clock;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.ManualTaskRepository;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.ManualTaskStatus;

@ApplicationScoped
public class ManualTasks {

    private final ManualTaskRepository tasks;
    private final Clock clock;

    public ManualTasks(ManualTaskRepository tasks, Clock clock) {
        this.tasks = tasks;
        this.clock = clock;
    }

    @Transactional
    public ManualTask open(UUID publicationId, String kind, String title, String instructions, String link) {
        return tasks.openIfAbsent(new ManualTask(UUID.randomUUID(), publicationId, kind, title, instructions, link,
                ManualTaskStatus.OPEN, clock.instant(), null));
    }
}
