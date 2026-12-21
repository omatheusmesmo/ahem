package dev.omatheusmesmo.ahem.application.security;

import java.time.Instant;

import dev.omatheusmesmo.ahem.domain.ApiKey;

/**
 * Tells whether the bootstrap key is still active while other keys exist. Such a key was meant for the first
 * start only, so it should be revoked once the admin has created the other keys.
 */
public final class BootstrapKeyPolicy {

    public static final String WARNING = "The bootstrap API key is still active while other API keys exist."
            + " Revoke it with an admin key (DELETE /api/v1/api-keys/{id}) and remove AHEM_BOOTSTRAP_API_KEY from the"
            + " environment.";

    private final Instant now;
    private boolean bootstrapActive;
    private boolean otherActive;

    public BootstrapKeyPolicy(Instant now) {
        this.now = now;
    }

    public void observe(ApiKey key) {
        if (!key.isActive(now)) {
            return;
        }
        if (ApiKeyService.BOOTSTRAP_KEY_NAME.equals(key.name())) {
            bootstrapActive = true;
        } else {
            otherActive = true;
        }
    }

    public boolean lingers() {
        return bootstrapActive && otherActive;
    }
}
