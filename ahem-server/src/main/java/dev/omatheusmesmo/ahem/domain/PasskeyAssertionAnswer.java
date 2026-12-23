package dev.omatheusmesmo.ahem.domain;

/** What the authenticator answered to an assertion, every binary field in base64url. */
public record PasskeyAssertionAnswer(
        String id,
        String rawId,
        String type,
        String clientDataJson,
        String authenticatorData,
        String signature,
        String userHandle) {
}
