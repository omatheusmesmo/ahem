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
    public ManualTask open(UUID ownerId, UUID publicationId, String kind, String title, String instructions, String link) {
        return tasks.openIfAbsent(ownerId, new ManualTask(UUID.randomUUID(), publicationId, kind, title, instructions, link,
                ManualTaskStatus.OPEN, clock.instant(), null));
    }

    @Transactional
    public ManualTask openNeedsAttention(UUID ownerId, UUID publicationId, String reason) {
        String instructions = reason != null && !reason.isBlank() ? reason : "Publication requires manual attention";
        return open(ownerId, publicationId, NEEDS_ATTENTION_KIND, NEEDS_ATTENTION_TITLE, instructions, null);
    }

    @Transactional
    public ManualTask openLinkedInMetrics(UUID ownerId, UUID publicationId, String permalink) {
        return open(ownerId, publicationId, LINKEDIN_METRICS_KIND, LINKEDIN_METRICS_TITLE, LINKEDIN_METRICS_INSTRUCTIONS,
                permalink);
    }

    @Transactional
    public ManualTask complete(UUID ownerId, UUID id) {
        ManualTask task = requireTask(ownerId, id);
        ManualTask completed = task.complete(clock.instant());
        return completed == task ? task : tasks.save(ownerId, completed);
    }

    @Transactional
    public ManualTask dismiss(UUID ownerId, UUID id) {
        ManualTask task = requireTask(ownerId, id);
        ManualTask dismissed = task.dismiss(clock.instant());
        return dismissed == task ? task : tasks.save(ownerId, dismissed);
    }

    @Transactional
    public void closeOpenNeedsAttention(UUID ownerId, UUID publicationId) {
        tasks.findByPublicationAndKind(ownerId, publicationId, NEEDS_ATTENTION_KIND)
                .filter(task -> task.status() == ManualTaskStatus.OPEN)
                .ifPresent(task -> tasks.save(ownerId, task.complete(clock.instant())));
    }

    @Transactional
    public void closeOpenLinkedInMetrics(UUID ownerId, UUID publicationId) {
        tasks.findByPublicationAndKind(ownerId, publicationId, LINKEDIN_METRICS_KIND)
                .filter(task -> task.status() == ManualTaskStatus.OPEN)
                .ifPresent(task -> tasks.save(ownerId, task.complete(clock.instant())));
    }

    public List<ManualTask> list(UUID ownerId, ManualTaskStatus status, String seriesSlug, PageRequest page) {
        return tasks.list(ownerId, status, seriesSlug, page);
    }

    public List<ManualTask> findOpenByPublicationIds(UUID ownerId, Collection<UUID> publicationIds) {
        return tasks.findOpenByPublicationIds(ownerId, publicationIds);
    }

    public long countOpen(UUID ownerId) {
        return tasks.countOpen(ownerId);
    }

    public ManualTask getById(UUID ownerId, UUID id) {
        return requireTask(ownerId, id);
    }

    private ManualTask requireTask(UUID ownerId, UUID id) {
        return tasks.findById(ownerId, id)
                .orElseThrow(() -> new ResourceNotFoundException("There is no manual task " + id));
    }
}
