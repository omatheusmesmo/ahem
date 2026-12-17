package dev.omatheusmesmo.ahem.application.oauth;

import dev.omatheusmesmo.ahem.domain.Network;

/**
 * Thrown when a social network has no registered OAuth provider or is disabled or missing client
 * credentials in configuration.
 */
public class NetworkNotConfiguredException extends RuntimeException {

    private final Network network;

    public NetworkNotConfiguredException(Network network, String message) {
        super(message);
        this.network = network;
    }

    public Network network() {
        return network;
    }
}
