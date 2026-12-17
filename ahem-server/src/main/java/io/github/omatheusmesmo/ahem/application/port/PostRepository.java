package io.github.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.omatheusmesmo.ahem.application.PageRequest;
import io.github.omatheusmesmo.ahem.domain.Post;

public interface PostRepository {

    Post save(Post post);

    Optional<Post> findById(UUID id);

    /**
     * Posts of a series ordered by ordinal.
     */
    List<Post> findBySeries(UUID seriesId, PageRequest page);
}
