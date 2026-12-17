package io.github.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import io.github.omatheusmesmo.ahem.application.port.SeriesRepository;
import io.github.omatheusmesmo.ahem.domain.Series;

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

    private static Series toDomain(SeriesEntity entity) {
        return new Series(entity.id, entity.slug, entity.title, ZoneId.of(entity.timezone));
    }
}
