package dev.omatheusmesmo.ahem.domain;

/**
 * Execution state of one persistent step inside a {@link Publication}.
 */
public enum PublicationStepStatus {
    PENDING,
    IN_PROGRESS,
    WAITING,
    DONE,
    FAILED
}
