package dev.omatheusmesmo.ahem.application.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.Publication;

public interface PublicationRepository {

    /**
     * Stores the publication with its items and returns it with the new version.
     *
     * @throws ConcurrentUpdateException when the stored version is not the one this publication was read with
     */
    Publication save(Publication publication);

    Optional<Publication> findById(UUID id);

    /**
     * Publications of a post ordered by creation time.
     */
    List<Publication> findByPost(UUID postId, PageRequest page);
}
