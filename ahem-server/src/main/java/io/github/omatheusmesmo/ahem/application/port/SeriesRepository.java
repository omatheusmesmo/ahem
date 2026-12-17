package io.github.omatheusmesmo.ahem.application.port;

import java.util.Optional;
import java.util.UUID;

import io.github.omatheusmesmo.ahem.domain.Series;

public interface SeriesRepository {

    Series save(Series series);

    Optional<Series> findById(UUID id);

    Optional<Series> findBySlug(String slug);
}
