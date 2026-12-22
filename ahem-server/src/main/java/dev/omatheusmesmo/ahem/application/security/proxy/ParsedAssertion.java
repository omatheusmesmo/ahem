package dev.omatheusmesmo.ahem.application.security.proxy;

/**
 * An assertion whose header was read and whose signature has not been checked yet.
 */
record ParsedAssertion(String keyId, String token) {

    @Override
    public String toString() {
        return "ParsedAssertion[keyId=" + ProxyAssertionVerifier.printable(keyId) + "]";
    }
}
