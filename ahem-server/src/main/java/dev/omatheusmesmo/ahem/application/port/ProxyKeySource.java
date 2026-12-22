package dev.omatheusmesmo.ahem.application.port;

import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * Downloads the signing keys that an identity-aware proxy publishes. The call blocks, so it never runs on an event
 * loop.
 */
public interface ProxyKeySource {

    List<PublishedKey> fetch(URI location, Duration timeout);

    /**
     * One JSON Web Key as published. Any field can be {@code null}.
     */
    record PublishedKey(String kid, String kty, String alg, String use, String modulus, String exponent) {
    }
}
