package dev.omatheusmesmo.ahem.application.web;

import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.content.SeriesService;
import dev.omatheusmesmo.ahem.application.task.AgendaConfig;
import dev.omatheusmesmo.ahem.application.task.AgendaLanguage;
import dev.omatheusmesmo.ahem.application.task.AgendaMarkdownRenderer;
import dev.omatheusmesmo.ahem.application.task.AgendaService;
import dev.omatheusmesmo.ahem.application.task.AgendaService.AgendaDay;
import dev.omatheusmesmo.ahem.application.task.AgendaService.AgendaPublication;
import dev.omatheusmesmo.ahem.application.task.AgendaService.AgendaView;
import dev.omatheusmesmo.ahem.domain.ManualTask;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;
import io.quarkus.runtime.annotations.RegisterForReflection;

@ApplicationScoped
public class AgendaUiService {

    private final SeriesService seriesService;
    private final AgendaService agendaService;
    private final AgendaConfig agendaConfig;

    AgendaUiService(SeriesService seriesService, AgendaService agendaService, AgendaConfig agendaConfig) {
        this.seriesService = seriesService;
        this.agendaService = agendaService;
        this.agendaConfig = agendaConfig;
    }

    @Transactional
    public Page build(UUID ownerId, String seriesSlug, String rawLang) {
        List<Series> allSeries = seriesService.list(ownerId, PageRequest.first(100));
        AgendaLanguage language = AgendaLanguage.parse(rawLang, agendaConfig.defaultLang());
        String selected = resolveSeriesSlug(seriesSlug, allSeries);
        if (selected.isBlank()) {
            return new Page(
                    allSeries,
                    "",
                    "",
                    Series.DEFAULT_TIMEZONE,
                    language.code(),
                    language.emptyMessage(),
                    List.of());
        }

        AgendaView view = agendaService.build(ownerId, selected, language.code());
        List<DayRow> days = view.days().stream()
                .map(day -> toDayRow(day, view.language()))
                .toList();

        return new Page(
                allSeries,
                view.seriesSlug(),
                view.seriesTitle(),
                view.timezone().getId(),
                view.language().code(),
                view.language().emptyMessage(),
                days);
    }

    @Transactional
    public MarkdownExport exportMarkdown(UUID ownerId, String seriesSlug, String rawLang) {
        List<Series> allSeries = seriesService.list(ownerId, PageRequest.first(100));
        String selected = resolveSeriesSlug(seriesSlug, allSeries);
        AgendaView view = agendaService.build(ownerId, selected, rawLang);
        String markdown = AgendaMarkdownRenderer.render(view);
        return new MarkdownExport(view.seriesSlug(), markdown);
    }

    private static String resolveSeriesSlug(String requested, List<Series> allSeries) {
        if (requested != null && !requested.isBlank()) {
            return requested.strip();
        }
        return allSeries.isEmpty() ? "" : allSeries.getFirst().slug();
    }

    private static DayRow toDayRow(AgendaDay day, AgendaLanguage lang) {
        List<PublicationRow> pubs = day.publications().stream()
                .map(entry -> toPublicationRow(entry, lang))
                .toList();
        return new DayRow(day.date().toString(), lang.dayHeading(day.date()), pubs);
    }

    private static PublicationRow toPublicationRow(AgendaPublication entry, AgendaLanguage lang) {
        Publication pub = entry.publication();
        boolean published = pub.status() == PublicationStatus.PUBLISHED;
        String permalink = published && pub.permalink() != null && !pub.permalink().isBlank()
                ? pub.permalink().strip()
                : null;
        List<TaskRow> tasks = entry.openTasks().stream()
                .map(AgendaUiService::toTaskRow)
                .toList();
        return new PublicationRow(
                pub.id(),
                published,
                entry.localTime(),
                lang.networkLabel(pub.network()),
                pub.format().name(),
                entry.postTitle(),
                lang.statusLabel(pub.status()),
                permalink,
                tasks);
    }

    private static TaskRow toTaskRow(ManualTask task) {
        String link = task.link() != null && !task.link().isBlank() ? task.link().strip() : null;
        return new TaskRow(task.id(), task.title(), task.instructions(), link);
    }

    public record MarkdownExport(String seriesSlug, String content) {
    }

    @RegisterForReflection
    public record Page(
            List<Series> seriesOptions,
            String seriesSlug,
            String seriesTitle,
            String zoneId,
            String lang,
            String emptyMessage,
            List<DayRow> days) {
    }

    @RegisterForReflection
    public record DayRow(String date, String heading, List<PublicationRow> publications) {
    }

    @RegisterForReflection
    public record PublicationRow(
            UUID id,
            boolean published,
            String localTime,
            String networkLabel,
            String formatName,
            String postTitle,
            String statusLabel,
            String permalink,
            List<TaskRow> openTasks) {
    }

    @RegisterForReflection
    public record TaskRow(UUID id, String title, String instructions, String link) {
    }
}
