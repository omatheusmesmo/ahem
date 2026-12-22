package dev.omatheusmesmo.ahem.client;

/** The proxy settings are wrong. The message never contains a header value. */
public final class ProxyConfigurationException extends RuntimeException {

    public ProxyConfigurationException(String message) {
        super(message);
    }
}
