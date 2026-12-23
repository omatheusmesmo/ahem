package dev.omatheusmesmo.ahem.application.oauth;

/**
 * Something found on this server before sending the user to a network.
 *
 * @param blocking whether the network is documented to refuse the connection, so that it is not started
 */
public record ConnectionCheck(boolean blocking, String problem, String fix) {
}
