package dev.omatheusmesmo.ahem.domain;

/**
 * The options of one ceremony.
 *
 * @param json what the browser gets
 * @param challenge base64url challenge the options carry
 */
public record PasskeyOptions(String json, String challenge) {
}
