package dev.omatheusmesmo.ahem.application.media;

/** An upload refused because of its length. */
public class UploadRefusedException extends RuntimeException {

    private final Reason reason;

    public UploadRefusedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    public enum Reason {
        LENGTH_MISMATCH,
        TOO_LARGE
    }
}
