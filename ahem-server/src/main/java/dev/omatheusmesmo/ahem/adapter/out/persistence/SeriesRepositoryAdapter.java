package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.DayOfWeek;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.domain.Series;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class SeriesRepositoryAdapter implements SeriesRepository {

    private final PanacheSeriesRepository seriesRepository;

    SeriesRepositoryAdapter(PanacheSeriesRepository seriesRepository) {
        this.seriesRepository = seriesRepository;
    }

    @Override
    @Transactional
    public Series save(Series series) {
        SeriesEntity entity = seriesRepository.findById(series.id());
        if (entity == null) {
            entity = new SeriesEntity();
            entity.id = series.id();
            entity.ownerUserId = series.ownerId();
        } else if (!entity.ownerUserId.equals(series.ownerId())) {
            throw new IllegalStateException("Series " + series.id() + " belongs to another user");
        }
        entity.slug = series.slug();
        entity.title = series.title();
        entity.timezone = series.timezone().getId();
        entity.quietWeekdays = series.quietWeekdays().stream().map(DayOfWeek::name).collect(Collectors.joining(","));
        seriesRepository.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<Series> findById(UUID ownerId, UUID id) {
        return seriesRepository.find("id = ?1 and ownerUserId = ?2", id, ownerId).firstResultOptional()
                .map(SeriesRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<Series> findBySlug(UUID ownerId, String slug) {
        return seriesRepository.find("ownerUserId = ?1 and slug = ?2", ownerId, slug).firstResultOptional()
                .map(SeriesRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<Series> list(UUID ownerId, PageRequest page) {
        return seriesRepository.find("ownerUserId", Sort.by("slug"), ownerId).page(Page.of(page.page(), page.size())).stream()
                .map(SeriesRepositoryAdapter::toDomain).toList();
    }

    private static Series toDomain(SeriesEntity entity) {
        List<String> quiet = entity.quietWeekdays.isEmpty() ? List.of() : List.of(entity.quietWeekdays.split(","));
        return new Series(entity.id, entity.ownerUserId, entity.slug, entity.title, ZoneId.of(entity.timezone),
                Series.weekdays(quiet));
    }
}
