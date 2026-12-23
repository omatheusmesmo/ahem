package dev.omatheusmesmo.ahem.domain;

import java.util.UUID;

/**
 * A registered WebAuthn credential: what is needed to verify its next assertion.
 *
 * @param credentialId base64url, as the authenticator names the credential
 * @param publicKey base64 of the X.509 encoding
 * @param algorithm COSE algorithm identifier
 * @param counter signature counter of the last accepted ceremony, zero for authenticators without one
 */
public record PasskeyCredential(
        String credentialId,
        String userName,
        UUID aaguid,
        String publicKey,
        long algorithm,
        long counter) {
}
