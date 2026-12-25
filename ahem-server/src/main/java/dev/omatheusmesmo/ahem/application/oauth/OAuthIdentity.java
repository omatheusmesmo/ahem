package dev.omatheusmesmo.ahem.application.oauth;

import java.util.Objects;

/**
 * Account identity fetched from the provider right after authorization.
 *
 * @param grantedScopes permissions that the lookup itself proved, or null when it proved none
 * @param longPosts whether the network says that the account may write longer posts than usual
 */
public record OAuthIdentity(String externalId, String handle, String displayName, String grantedScopes,
        boolean longPosts) {

    public OAuthIdentity(String externalId, String handle, String displayName) {
        this(externalId, handle, displayName, null);
    }

    public OAuthIdentity(String externalId, String handle, String displayName, String grantedScopes) {
        this(externalId, handle, displayName, grantedScopes, false);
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
