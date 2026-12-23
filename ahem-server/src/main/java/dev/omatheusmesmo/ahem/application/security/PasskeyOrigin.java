package dev.omatheusmesmo.ahem.application.security;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.eclipse.microprofile.config.Config;

import dev.omatheusmesmo.ahem.domain.DomainException;
import io.quarkus.runtime.StartupEvent;

/**
 * The one origin passkeys work on. The WebAuthn extension derives an unset origin and relying party id from the
 * request, so no ceremony runs without this setting, and nothing else may set the two.
 */
@ApplicationScoped
public class PasskeyOrigin {

    static final String EXTENSION_ORIGINS = "quarkus.webauthn.origins";
    static final String EXTENSION_RELYING_PARTY_ID = "quarkus.webauthn.relying-party.id";

    private static final Pattern ORIGIN = Pattern.compile("(https?)://([a-z0-9.-]+)(?::(\\d{1,5}))?");
    private static final Pattern IP_ADDRESS_ENDING = Pattern.compile("\\d+|0x[0-9a-f]*");
    private static final int HIGHEST_PORT = 65_535;

    private final PasskeyConfig passkeys;
    private final Config config;

    public PasskeyOrigin(PasskeyConfig passkeys, Config config) {
        this.passkeys = passkeys;
        this.config = config;
    }

    void onStart(@Observes StartupEvent started) {
        verify(passkeys.origin(),
                config.getOptionalValues(EXTENSION_ORIGINS, String.class).orElse(List.of()),
                config.getOptionalValue(EXTENSION_RELYING_PARTY_ID, String.class));
    }

    public void require() {
        if (passkeys.origin().isEmpty()) {
            throw new DomainException("Passkeys are not set up on this server");
        }
    }

    /** The host name passkeys are registered on, empty while passkeys are off. */
    public Optional<String> relyingPartyId() {
        return passkeys.origin().map(origin -> URI.create(origin).getHost());
    }

    public Optional<String> configured() {
        return passkeys.origin();
    }

    static void verify(Optional<String> origin, List<String> extensionOrigins, Optional<String> relyingPartyId) {
        origin.ifPresent(PasskeyOrigin::verifyForm);
        if (!extensionOrigins.equals(origin.stream().toList())) {
            throw new IllegalStateException(EXTENSION_ORIGINS + " (QUARKUS_WEBAUTHN_ORIGINS) is set on its own."
                    + " Remove it and set AHEM_SECURITY_PASSKEYS_ORIGIN.");
        }
        if (relyingPartyId.isPresent()) {
            throw new IllegalStateException(EXTENSION_RELYING_PARTY_ID + " (QUARKUS_WEBAUTHN_RELYING_PARTY_ID) is set."
                    + " Remove it: the relying party id is the host of AHEM_SECURITY_PASSKEYS_ORIGIN.");
        }
    }

    private static void verifyForm(String origin) {
        Matcher parts = ORIGIN.matcher(origin);
        if (!parts.matches()) {
            throw invalid("is not an origin. Write it as https://host or http://localhost, with an optional :port,"
                    + " in lower case and with no path or trailing slash");
        }
        boolean secure = "https".equals(parts.group(1));
        String host = parts.group(2);
        if (!secure && !"localhost".equals(host)) {
            throw invalid("uses http. Browsers allow passkeys over http on localhost only");
        }
        verifyDomainName(host);
        if (parts.group(3) != null) {
            verifyPort(Integer.parseInt(parts.group(3)), secure ? 443 : 80);
        }
    }

    private static void verifyDomainName(String host) {
        String[] labels = host.split("\\.", -1);
        for (String label : labels) {
            if (label.isEmpty() || label.startsWith("-") || label.endsWith("-")) {
                throw invalid("does not name a valid host");
            }
        }
        if (IP_ADDRESS_ENDING.matcher(labels[labels.length - 1]).matches()) {
            throw invalid("names an IP address. Browsers allow passkeys on a domain name or localhost only");
        }
    }

    private static void verifyPort(int port, int defaultPort) {
        if (port < 1 || port > HIGHEST_PORT) {
            throw invalid("has a port outside 1 to " + HIGHEST_PORT);
        }
        if (port == defaultPort) {
            throw invalid("names the default port, which browsers leave out of the origin. Remove it");
        }
    }

    private static IllegalStateException invalid(String problem) {
        return new IllegalStateException("ahem.security.passkeys.origin (AHEM_SECURITY_PASSKEYS_ORIGIN) " + problem
                + ", or remove it to leave passkeys off.");
    }
}
