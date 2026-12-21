package dev.omatheusmesmo.ahem.application.task;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.port.ManualTaskRepository;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.ManualTaskStatus;

@ApplicationScoped
public class ManualTasks {

    public static final String NEEDS_ATTENTION_KIND = "NEEDS_ATTENTION";
    public static final String NEEDS_ATTENTION_TITLE = "Publication needs attention";
    public static final String LINKEDIN_METRICS_KIND = "LINKEDIN_METRICS";
    public static final String LINKEDIN_METRICS_TITLE = "Enter LinkedIn numbers";
    public static final String LINKEDIN_METRICS_INSTRUCTIONS = "Open LinkedIn post analytics and enter: "
            + "impressions, likes (reactions), comments, reposts, saves, profileVisits (profile viewers), "
            + "follows (followers gained), linkClicks, and for videos also videoViews and avgWatchSeconds.";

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

    @Transactional
    public ManualTask openNeedsAttention(UUID publicationId, String reason) {
        String instructions = reason != null && !reason.isBlank() ? reason : "Publication requires manual attention";
        return open(publicationId, NEEDS_ATTENTION_KIND, NEEDS_ATTENTION_TITLE, instructions, null);
    }

    @Transactional
    public ManualTask openLinkedInMetrics(UUID publicationId, String permalink) {
        return open(publicationId, LINKEDIN_METRICS_KIND, LINKEDIN_METRICS_TITLE, LINKEDIN_METRICS_INSTRUCTIONS,
                permalink);
    }

    @Transactional
    public ManualTask complete(UUID id) {
        ManualTask task = requireTask(id);
        ManualTask completed = task.complete(clock.instant());
        return completed == task ? task : tasks.save(completed);
    }

    @Transactional
    public ManualTask dismiss(UUID id) {
        ManualTask task = requireTask(id);
        ManualTask dismissed = task.dismiss(clock.instant());
        return dismissed == task ? task : tasks.save(dismissed);
    }

    @Transactional
    public void closeOpenNeedsAttention(UUID publicationId) {
        tasks.findByPublicationAndKind(publicationId, NEEDS_ATTENTION_KIND)
                .filter(task -> task.status() == ManualTaskStatus.OPEN)
                .ifPresent(task -> tasks.save(task.complete(clock.instant())));
    }

    @Transactional
    public void closeOpenLinkedInMetrics(UUID publicationId) {
        tasks.findByPublicationAndKind(publicationId, LINKEDIN_METRICS_KIND)
                .filter(task -> task.status() == ManualTaskStatus.OPEN)
                .ifPresent(task -> tasks.save(task.complete(clock.instant())));
    }

    public List<ManualTask> list(ManualTaskStatus status, String seriesSlug, PageRequest page) {
        return tasks.list(status, seriesSlug, page);
    }

    public List<ManualTask> findOpenByPublicationIds(Collection<UUID> publicationIds) {
        return tasks.findOpenByPublicationIds(publicationIds);
    }

    public long countOpen() {
        return tasks.countOpen();
    }

    public ManualTask getById(UUID id) {
        return requireTask(id);
    }

    private ManualTask requireTask(UUID id) {
        return tasks.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("There is no manual task " + id));
    }
}
