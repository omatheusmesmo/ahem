package dev.omatheusmesmo.ahem.application.publishing;

import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;

/**
 * A publication was created or its status changed, whoever caused it. Fired inside the transaction that writes the
 * row.
 *
 * @param from {@code null} for a new publication
 */
public record PublicationSaved(
        UUID publicationId,
        UUID accountId,
        UUID ownerId,
        Network network,
        PublicationStatus from,
        PublicationStatus to,
        String reason) {
}
