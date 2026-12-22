package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;

/**
 * The instance wide lock down switch. While it is active nothing is published. After it is lifted, a publication
 * goes out only if a person approved or scheduled it after that moment, so that nothing whose time passed during
 * the lock down is sent in a burst.
 *
 * @param liftedAt when the last lock down ended, kept when a new one starts, {@code null} if none ever ended
 */
public record Lockdown(boolean active, Instant enteredAt, String enteredBy, Instant liftedAt, String liftedBy) {

    public static Lockdown never() {
        return new Lockdown(false, null, null, null, null);
    }

    /**
     * Entering while already active keeps the moment the lock down started.
     */
    public Lockdown entered(Instant now, String actor) {
        return active ? this : new Lockdown(true, now, actor, liftedAt, liftedBy);
    }

    public Lockdown lifted(Instant now, String actor) {
        if (!active) {
            throw new DomainException("There is no lock down to lift");
        }
        return new Lockdown(false, enteredAt, enteredBy, now, actor);
    }

    /**
     * Whether the publication may not be sent now.
     */
    public boolean blocks(Publication publication) {
        return active || holds(publication);
    }

    /**
     * Whether the publication still dates from before the last lock down ended: neither its approval nor its slot
     * is later than that.
     */
    public boolean holds(Publication publication) {
        return liftedAt != null && !isAfterLift(publication.approvedAt()) && !isAfterLift(publication.scheduledAt());
    }

    private boolean isAfterLift(Instant instant) {
        return instant != null && instant.isAfter(liftedAt);
    }
}
