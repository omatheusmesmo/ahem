package dev.omatheusmesmo.ahem.application.web;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.content.SeriesService;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.ManualTaskStatus;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.Series;
import io.quarkus.runtime.annotations.RegisterForReflection;

@ApplicationScoped
public class TasksUiService {

    private static final int MAX_TASKS = 100;

    private final ManualTasks manualTasks;
    private final PublicationRepository publications;
    private final PostRepository posts;
    private final SeriesRepository seriesRepository;
    private final SeriesService seriesService;

    TasksUiService(
            ManualTasks manualTasks,
            PublicationRepository publications,
            PostRepository posts,
            SeriesRepository seriesRepository,
            SeriesService seriesService) {
        this.manualTasks = manualTasks;
        this.publications = publications;
        this.posts = posts;
        this.seriesRepository = seriesRepository;
        this.seriesService = seriesService;
    }

    @Transactional
    public Page build(UUID ownerId, String seriesSlug) {
        List<Series> allSeries = seriesService.list(ownerId, PageRequest.first(100));
        String normalizedSeries = seriesSlug == null || seriesSlug.isBlank() ? null : seriesSlug.strip();
        List<ManualTask> openTasks = manualTasks.list(ownerId, ManualTaskStatus.OPEN, normalizedSeries,
                PageRequest.first(MAX_TASKS));

        Map<UUID, Optional<Publication>> pubCache = new HashMap<>();
        Map<UUID, Optional<Post>> postCache = new HashMap<>();
        Map<UUID, Optional<Series>> seriesCache = new HashMap<>();

        Map<LocalDate, List<TaskItem>> grouped = new TreeMap<>();
        for (ManualTask task : openTasks) {
            Publication pub = pubCache
                    .computeIfAbsent(task.publicationId(), id -> publications.findById(ownerId, id))
                    .orElse(null);
            Post post = pub == null || pub.postId() == null
                    ? null
                    : postCache.computeIfAbsent(pub.postId(), id -> posts.findById(ownerId, id)).orElse(null);
            Series series = post == null
                    ? null
                    : seriesCache.computeIfAbsent(post.seriesId(), id -> seriesRepository.findById(ownerId, id)).orElse(null);

            ZoneId zone = series != null ? series.timezone() : ZoneOffset.UTC;
            Instant referenceTime = referenceInstant(pub, task);
            LocalDate day = referenceTime.atZone(zone).toLocalDate();

            String permalink = resolvePermalink(task, pub);
            String networkLabel = pub == null ? "" : networkLabel(pub.network());
            String postTitle = post == null ? null : post.title();
            String taskSeriesSlug = series == null ? null : series.slug();
            boolean linkedInMetrics = ManualTasks.LINKEDIN_METRICS_KIND.equals(task.kind());

            TaskItem item = new TaskItem(
                    task.id(),
                    task.publicationId(),
                    task.kind(),
                    task.title(),
                    task.instructions(),
                    permalink,
                    networkLabel,
                    postTitle,
                    taskSeriesSlug,
                    linkedInMetrics);
            grouped.computeIfAbsent(day, ignored -> new ArrayList<>()).add(item);
        }

        List<DayGroup> days = grouped.entrySet().stream()
                .map(entry -> new DayGroup(entry.getKey().toString(), List.copyOf(entry.getValue())))
                .toList();

        return new Page(allSeries, normalizedSeries == null ? "" : normalizedSeries, openTasks.size(), days);
    }

    private static Instant referenceInstant(Publication pub, ManualTask task) {
        if (pub != null && pub.publishedAt() != null) {
            return pub.publishedAt();
        }
        if (pub != null && pub.scheduledAt() != null) {
            return pub.scheduledAt();
        }
        return task.createdAt();
    }

    private static String resolvePermalink(ManualTask task, Publication pub) {
        if (task.link() != null && !task.link().isBlank()) {
            return task.link().strip();
        }
        if (pub != null && pub.permalink() != null && !pub.permalink().isBlank()) {
            return pub.permalink().strip();
        }
        return null;
    }

    private static String networkLabel(Network network) {
        return switch (network) {
            case X -> "X";
            case LINKEDIN -> "LinkedIn";
            case INSTAGRAM -> "Instagram";
            case YOUTUBE -> "YouTube";
        };
    }

    @RegisterForReflection
    public record Page(
            List<Series> seriesOptions,
            String seriesSlug,
            int totalOpen,
            List<DayGroup> days) {
    }

    @RegisterForReflection
    public record DayGroup(String date, List<TaskItem> tasks) {
    }

    @RegisterForReflection
    public record TaskItem(
            UUID id,
            UUID publicationId,
            String kind,
            String title,
            String instructions,
            String permalink,
            String networkLabel,
            String postTitle,
            String seriesSlug,
            boolean linkedInMetrics) {
    }
}
