package dev.omatheusmesmo.ahem.application.security.proxy;

import java.util.Locale;
import java.util.Optional;

/**
 * Who the identity-aware proxy says is calling, taken from a verified assertion. A person has an e-mail address, a
 * service token has a common name and no address.
 */
public record ProxyIdentity(Optional<String> email, Optional<String> commonName) {

    public boolean hasEmail(String expected) {
        return email.filter(address -> address.toLowerCase(Locale.ROOT).equals(expected.toLowerCase(Locale.ROOT)))
                .isPresent();
    }

    /**
     * The name written to the audit log.
     */
    public String label() {
        return email.or(() -> commonName.map(name -> "service-token:" + name)).orElse("unknown");
    }
}
