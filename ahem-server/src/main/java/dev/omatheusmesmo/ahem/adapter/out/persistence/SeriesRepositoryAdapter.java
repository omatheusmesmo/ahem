package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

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
        }
        entity.slug = series.slug();
        entity.title = series.title();
        entity.timezone = series.timezone().getId();
        seriesRepository.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<Series> findById(UUID id) {
        return seriesRepository.findByIdOptional(id).map(SeriesRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public Optional<Series> findBySlug(String slug) {
        return seriesRepository.find("slug", slug).firstResultOptional().map(SeriesRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<Series> list(PageRequest page) {
        return seriesRepository.findAll(Sort.by("slug")).page(Page.of(page.page(), page.size())).stream()
                .map(SeriesRepositoryAdapter::toDomain).toList();
    }

    private static Series toDomain(SeriesEntity entity) {
        return new Series(entity.id, entity.slug, entity.title, ZoneId.of(entity.timezone));
    }
}
