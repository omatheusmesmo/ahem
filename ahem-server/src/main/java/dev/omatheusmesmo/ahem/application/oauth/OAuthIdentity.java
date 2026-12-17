package dev.omatheusmesmo.ahem.application.oauth;

import java.util.Objects;

/**
 * Account identity fetched from the provider right after authorization.
 */
public record OAuthIdentity(String externalId, String handle, String displayName) {

    public OAuthIdentity {
        Objects.requireNonNull(externalId, "externalId");
        Objects.requireNonNull(handle, "handle");
        if (externalId.isBlank()) {
            throw new IllegalArgumentException("externalId cannot be blank");
        }
        if (handle.isBlank()) {
            throw new IllegalArgumentException("handle cannot be blank");
        }
    }
}
