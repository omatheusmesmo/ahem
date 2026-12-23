package dev.omatheusmesmo.ahem.application.oauth;

/** A pasted token connected nothing. The message never holds the token or what the network answered. */
public class PastedTokenRefusedException extends RuntimeException {

    private final ConnectionFailure failure;

    public PastedTokenRefusedException(String message, ConnectionFailure failure) {
        super(message);
        this.failure = failure;
    }

    public ConnectionFailure failure() {
        return failure;
    }
}
