package dev.omatheusmesmo.ahem.application.oauth;

import java.net.URI;
import java.time.Instant;
import java.util.Objects;

public record OAuthAuthorization(URI authorizationUrl, Instant expiresAt) {

    public OAuthAuthorization {
        Objects.requireNonNull(authorizationUrl, "authorizationUrl");
        Objects.requireNonNull(expiresAt, "expiresAt");
    }
}
