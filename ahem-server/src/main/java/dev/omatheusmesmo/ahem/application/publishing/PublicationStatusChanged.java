package dev.omatheusmesmo.ahem.application.publishing;

import java.time.Instant;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.PublicationStatus;

/**
 * CDI event fired strictly after the transaction changing a publication's status commits.
 */
public record PublicationStatusChanged(
        UUID publicationId,
        PublicationStatus from,
        PublicationStatus to,
        Instant at) {
}
