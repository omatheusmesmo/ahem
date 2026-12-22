package dev.omatheusmesmo.ahem.application.security.proxy;

public sealed interface ProxyAssertionResult {

    record Accepted(ProxyIdentity identity) implements ProxyAssertionResult {
    }

    /**
     * @param keyId the key id of the refused assertion, or empty when none could be read. It comes from the caller,
     *        so it is shortened and stripped of anything but printable ASCII.
     */
    record Rejected(Reason reason, String keyId) implements ProxyAssertionResult {
    }

    enum Reason {
        MISSING("the request reached the origin without a proxy assertion"),
        MALFORMED("the assertion is not a well-formed signed JWT"),
        ALGORITHM("the assertion is not signed with RS256"),
        KEYS_UNAVAILABLE("the signing keys of the issuer could not be fetched"),
        UNKNOWN_KEY("the issuer does not publish the signing key"),
        SIGNATURE("the signature does not verify"),
        ISSUER("the issuer does not match the configured issuer"),
        AUDIENCE("the audience is not one of the configured audiences"),
        EXPIRED("the assertion has expired"),
        NOT_YET_VALID("the assertion is not valid yet");

        private final String description;

        Reason(String description) {
            this.description = description;
        }

        public String description() {
            return description;
        }
    }
}
