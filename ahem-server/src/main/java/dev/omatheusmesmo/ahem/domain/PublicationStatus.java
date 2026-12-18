package dev.omatheusmesmo.ahem.domain;

import java.util.Set;

/**
 * Life cycle of a publication. The allowed moves are
 * {@code DRAFT -> SCHEDULED -> APPROVED -> PUBLISHING -> PUBLISHED | FAILED | NEEDS_ATTENTION},
 * {@code FAILED -> APPROVED} (retry), and {@code CANCELLED} from {@code DRAFT}, {@code SCHEDULED} or
 * {@code APPROVED}. Everything else is rejected.
 */
public enum PublicationStatus {
    DRAFT,
    SCHEDULED,
    APPROVED,
    PUBLISHING,
    PUBLISHED,
    FAILED,
    NEEDS_ATTENTION,
    CANCELLED;

    public Set<PublicationStatus> allowedTargets() {
        return switch (this) {
            case DRAFT -> Set.of(SCHEDULED, CANCELLED);
            case SCHEDULED -> Set.of(APPROVED, CANCELLED);
            case APPROVED -> Set.of(SCHEDULED, PUBLISHING, CANCELLED);
            case PUBLISHING -> Set.of(PUBLISHED, FAILED, NEEDS_ATTENTION);
            case FAILED -> Set.of(APPROVED);
            case PUBLISHED, NEEDS_ATTENTION, CANCELLED -> Set.of();
        };
    }

    public boolean canTransitionTo(PublicationStatus target) {
        return allowedTargets().contains(target);
    }
}
