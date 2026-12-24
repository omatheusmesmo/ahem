package dev.omatheusmesmo.ahem.application.port;

import java.util.Optional;

/**
 * Reads what a network answered to a failed call of a connection: the OAuth error code of the token endpoint, or
 * the status and reason of a refused identity lookup.
 */
public interface TokenErrorReader {

    Optional<String> errorCode(RuntimeException failure);

    /** Empty when the network gave no HTTP answer. */
    Optional<Refusal> refusal(RuntimeException failure);

    /**
     * @param reason the reason code of the answer, or null
     */
    record Refusal(int status, String reason) {

        public boolean isClientError() {
            return status >= 400 && status < 500;
        }
    }
}
