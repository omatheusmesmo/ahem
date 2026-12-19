package dev.omatheusmesmo.ahem.application.media;

public final class ImageTranscodingUnavailableException extends RuntimeException {

    public ImageTranscodingUnavailableException() {
        super("Native AWT image support is unavailable; Instagram publishing needs operator attention");
    }

    public ImageTranscodingUnavailableException(Throwable cause) {
        super("Native AWT image support is unavailable; Instagram publishing needs operator attention", cause);
    }
}
