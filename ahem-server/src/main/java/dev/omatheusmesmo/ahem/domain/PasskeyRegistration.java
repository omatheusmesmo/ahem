package dev.omatheusmesmo.ahem.domain;

/** What a verified registration established. */
public record PasskeyRegistration(PasskeyCredential credential, String relyingPartyId) {
}
