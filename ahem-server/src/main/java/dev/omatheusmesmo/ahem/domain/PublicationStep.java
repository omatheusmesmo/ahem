package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One crash-safe remote step belonging to a {@link Publication}. Step state is updated in its own
 * transaction before and after calling an external social network adapter.
 */
public record PublicationStep(
        UUID id,
        UUID publicationId,
        int position,
        String action,
        PublicationStepStatus status,
        String externalRef,
        String state,
        int attempts,
        int waitCount,
        Instant nextAttemptAt,
        String lastError,
        Instant updatedAt) {

    public PublicationStep {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(publicationId, "publicationId");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(updatedAt, "updatedAt");
        if (position < 0) {
            throw new DomainException("Step position cannot be negative: " + position);
        }
        if (attempts < 0 || waitCount < 0) {
            throw new DomainException("Step counters cannot be negative");
        }
    }

    public static PublicationStep pending(UUID id, UUID publicationId, int position, String action, Instant now) {
        return new PublicationStep(id, publicationId, position, action, PublicationStepStatus.PENDING, null, null, 0,
                0, null, null, now);
    }

    public PublicationStep markInProgress(Instant now) {
        return new PublicationStep(id, publicationId, position, action, PublicationStepStatus.IN_PROGRESS, externalRef,
                state, attempts, waitCount, null, lastError, now);
    }

    public PublicationStep markDone(String newExternalRef, String newState, Instant now) {
        return new PublicationStep(id, publicationId, position, action, PublicationStepStatus.DONE,
                newExternalRef != null ? newExternalRef : externalRef,
                newState != null ? newState : state,
                attempts, waitCount, null, null, now);
    }

    public PublicationStep markWaiting(Instant nextAttempt, String newState, Instant now) {
        return new PublicationStep(id, publicationId, position, action, PublicationStepStatus.WAITING, externalRef,
                newState != null ? newState : state,
                attempts, waitCount + 1, nextAttempt, lastError, now);
    }

    public PublicationStep markRetryable(String reason, Instant nextAttempt, Instant now) {
        return new PublicationStep(id, publicationId, position, action, PublicationStepStatus.WAITING, externalRef,
                state, attempts + 1, waitCount, nextAttempt, reason, now);
    }

    public PublicationStep markFailed(String reason, Instant now) {
        return markFailed(reason, null, now);
    }

    public PublicationStep markFailed(String reason, String newState, Instant now) {
        return new PublicationStep(id, publicationId, position, action, PublicationStepStatus.FAILED, externalRef,
                newState != null ? newState : state, attempts, waitCount, null, reason, now);
    }

    public PublicationStep withError(String reason, Instant now) {
        return new PublicationStep(id, publicationId, position, action, status, externalRef, state, attempts, waitCount,
                nextAttemptAt, reason, now);
    }
}
