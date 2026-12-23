package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.Post;

public interface PostRepository {

    Post save(UUID ownerId, Post post);

    Optional<Post> findById(UUID ownerId, UUID id);

    List<Post> findBySeries(UUID ownerId, UUID seriesId, PageRequest page);

    Optional<Post> findBySeriesAndOrdinal(UUID ownerId, UUID seriesId, int ordinal);

    List<Post> listAllBySeries(UUID ownerId, UUID seriesId);

    /** The largest ordinal used in the series, or 0 when it has no post. */
    int highestOrdinal(UUID ownerId, UUID seriesId);

    boolean existsByOwner(UUID ownerId);
}
