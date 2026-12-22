package dev.omatheusmesmo.ahem.application.security.proxy;

/**
 * A decoded assertion whose signature has not been checked yet. The claims must not be used before it is.
 */
record ParsedAssertion(String keyId, byte[] signedContent, byte[] signature, AssertionClaims claims) {
}
