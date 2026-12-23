package dev.omatheusmesmo.ahem.application.port;

import java.util.Optional;

/**
 * Reads the OAuth error code out of a failed call to the token endpoint of a network.
 */
public interface TokenErrorReader {

    Optional<String> errorCode(RuntimeException failure);
}
