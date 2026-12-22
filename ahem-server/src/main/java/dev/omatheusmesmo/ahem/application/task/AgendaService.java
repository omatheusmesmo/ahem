package dev.omatheusmesmo.ahem.application.task;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.Series;

@ApplicationScoped
public class AgendaService {

    private static final DateTimeFormatter LOCAL_TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final SeriesRepository seriesRepository;
    private final PostRepository posts;
    private final PublicationRepository publications;
    private final ManualTasks manualTasks;
    private final AgendaConfig agendaConfig;

    public AgendaService(SeriesRepository seriesRepository, PostRepository posts, PublicationRepository publications,
            ManualTasks manualTasks, AgendaConfig agendaConfig) {
        this.seriesRepository = seriesRepository;
        this.posts = posts;
        this.publications = publications;
        this.manualTasks = manualTasks;
        this.agendaConfig = agendaConfig;
    }

    public AgendaView build(UUID ownerId, String seriesSlug, String rawLang) {
        AgendaLanguage language = AgendaLanguage.parse(rawLang, agendaConfig.defaultLang());
        Series series = seriesRepository.findBySlug(ownerId, seriesSlug)
                .orElseThrow(() -> new ResourceNotFoundException("There is no series " + seriesSlug));

        Map<UUID, String> postTitles = new HashMap<>();
        for (Post post : posts.listAllBySeries(ownerId, series.id())) {
            postTitles.put(post.id(), post.title());
        }

        List<Publication> scheduled = publications.findScheduledBySeries(ownerId, seriesSlug, null, null);
        List<UUID> publicationIds = scheduled.stream().map(Publication::id).toList();
        Map<UUID, List<ManualTask>> openTasksByPublication = new HashMap<>();
        for (ManualTask task : manualTasks.findOpenByPublicationIds(ownerId, publicationIds)) {
            openTasksByPublication.computeIfAbsent(task.publicationId(), ignored -> new ArrayList<>()).add(task);
        }

        ZoneId zone = series.timezone();
        Map<LocalDate, List<AgendaPublication>> grouped = new LinkedHashMap<>();
        for (Publication pub : scheduled) {
            ZonedDateTime local = pub.scheduledAt().atZone(zone);
            LocalDate day = local.toLocalDate();
            String postTitle = pub.postId() == null ? null : postTitles.get(pub.postId());
            List<ManualTask> openTasks = List.copyOf(openTasksByPublication.getOrDefault(pub.id(), List.of()));
            AgendaPublication entry = new AgendaPublication(pub, postTitle, LOCAL_TIME.format(local), openTasks);
            grouped.computeIfAbsent(day, ignored -> new ArrayList<>()).add(entry);
        }

        List<AgendaDay> days = grouped.entrySet().stream()
                .map(entry -> new AgendaDay(entry.getKey(), List.copyOf(entry.getValue())))
                .toList();
        return new AgendaView(series.slug(), series.title(), zone, language, days);
    }

    public record AgendaView(
            String seriesSlug,
            String seriesTitle,
            ZoneId timezone,
            AgendaLanguage language,
            List<AgendaDay> days) {
    }

    public record AgendaDay(LocalDate date, List<AgendaPublication> publications) {
    }

    public record AgendaPublication(
            Publication publication,
            String postTitle,
            String localTime,
            List<ManualTask> openTasks) {
    }
}
