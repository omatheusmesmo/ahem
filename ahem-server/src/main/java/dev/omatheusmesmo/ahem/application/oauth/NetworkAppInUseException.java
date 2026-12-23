package dev.omatheusmesmo.ahem.application.oauth;

/** The developer app cannot be removed or replaced while connected accounts depend on it. */
public class NetworkAppInUseException extends RuntimeException {

    public NetworkAppInUseException(String message) {
        super(message);
    }
}
