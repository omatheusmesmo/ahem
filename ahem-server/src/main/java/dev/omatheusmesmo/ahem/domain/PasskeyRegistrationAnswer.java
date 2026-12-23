package dev.omatheusmesmo.ahem.domain;

import java.util.List;

/**
 * What the authenticator answered to a registration, every binary field in base64url.
 *
 * @param transports the names the browser reported, which no signature covers
 */
public record PasskeyRegistrationAnswer(
        String id,
        String rawId,
        String type,
        String clientDataJson,
        String attestationObject,
        List<String> transports) {

    public PasskeyRegistrationAnswer {
        transports = transports == null ? List.of() : List.copyOf(transports);
    }
}
