package dev.omatheusmesmo.ahem.client;

/** The proxy token command gave no usable token. The message never contains its output. */
public final class ProxyTokenException extends RuntimeException {

    public ProxyTokenException(String message) {
        super(message);
    }
}
