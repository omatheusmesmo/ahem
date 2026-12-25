package dev.omatheusmesmo.ahem.application;

import java.util.UUID;

/**
 * Someone else changed the same record after it was read. The caller reads it again and retries.
 */
public class ConcurrentUpdateException extends RuntimeException {

    private final UUID id;

    public ConcurrentUpdateException(String what, UUID id) {
        super(what + " " + id + " was changed by someone else");
        this.id = id;
    }

    private ConcurrentUpdateException(UUID id, String message) {
        super(message);
        this.id = id;
    }

    /** An approval of a publication that is no longer the version the person was shown. */
    public static ConcurrentUpdateException changedSinceReview(UUID id) {
        return new ConcurrentUpdateException(id, "Publication " + id + " changed after it was shown, so nothing was"
                + " approved. Look at it again, then approve.");
    }

    /** A series shift whose preview no longer says what would happen. */
    public static ConcurrentUpdateException changedSincePreview(UUID seriesId) {
        return new ConcurrentUpdateException(seriesId, "The plan changed after it was shown, so nothing was moved."
                + " Preview it again, then apply.");
    }

    public UUID id() {
        return id;
    }
}
