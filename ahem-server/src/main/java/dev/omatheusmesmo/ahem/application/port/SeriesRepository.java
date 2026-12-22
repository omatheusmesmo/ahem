package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.Series;

public interface SeriesRepository {

    Series save(Series series);

    Optional<Series> findById(UUID ownerId, UUID id);

    Optional<Series> findBySlug(UUID ownerId, String slug);

    List<Series> list(UUID ownerId, PageRequest page);
}
