package dev.omatheusmesmo.ahem.domain;

/** What the authenticator answered to a registration, every binary field in base64url. */
public record PasskeyRegistrationAnswer(
        String id,
        String rawId,
        String type,
        String clientDataJson,
        String attestationObject) {
}
