package dev.omatheusmesmo.ahem.application.media;

public class MediaInUseException extends RuntimeException {

    public MediaInUseException(String message) {
        super(message);
    }
}
