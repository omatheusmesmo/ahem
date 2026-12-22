package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.PublicationStep;

public interface PublicationStepRepository {

    List<PublicationStep> findByPublication(UUID ownerId, UUID publicationId);

    PublicationStep save(PublicationStep step);

    void saveAll(List<PublicationStep> steps);

    void resetFailedSteps(UUID ownerId, UUID publicationId, Instant now);
}
