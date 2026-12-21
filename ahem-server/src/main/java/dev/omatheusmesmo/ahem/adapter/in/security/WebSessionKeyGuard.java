package dev.omatheusmesmo.ahem.adapter.in.security;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.eclipse.microprofile.config.Config;

import io.quarkus.runtime.StartupEvent;

/**
 * Refuses to start when a session encryption key is configured but too short to protect the session cookies. An
 * unset or blank key is not an error: {@link WebSessionCodec} then uses a random key for the life of the process.
 */
@ApplicationScoped
public class WebSessionKeyGuard {

    static final String KEY_PROPERTY = "quarkus.http.auth.session.encryption-key";
    static final int MINIMUM_CHARACTERS = 32;

    private final Config config;

    public WebSessionKeyGuard(Config config) {
        this.config = config;
    }

    void onStart(@Observes StartupEvent started) {
        verify(config.getOptionalValue(KEY_PROPERTY, String.class).orElse(null));
    }

    static void verify(String configured) {
        if (configured == null || configured.isBlank()) {
            return;
        }
        if (configured.strip().length() < MINIMUM_CHARACTERS) {
            throw new IllegalStateException(KEY_PROPERTY + " is too short. Use at least " + MINIMUM_CHARACTERS
                    + " characters, for example the output of: openssl rand -base64 32. Set it with"
                    + " QUARKUS_HTTP_AUTH_SESSION_ENCRYPTION_KEY or AHEM_SESSION_ENCRYPTION_KEY_FILE. Changing it"
                    + " signs every user out.");
        }
    }
}
