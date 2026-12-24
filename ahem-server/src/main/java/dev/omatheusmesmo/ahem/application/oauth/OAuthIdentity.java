package dev.omatheusmesmo.ahem.application.oauth;

import java.util.Objects;

/**
 * Account identity fetched from the provider right after authorization.
 *
 * @param grantedScopes permissions that the lookup itself proved, or null when it proved none
 */
public record OAuthIdentity(String externalId, String handle, String displayName, String grantedScopes) {

    public OAuthIdentity(String externalId, String handle, String displayName) {
        this(externalId, handle, displayName, null);
    }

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
