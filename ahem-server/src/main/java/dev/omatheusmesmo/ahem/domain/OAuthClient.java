package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * A dynamically registered public OAuth 2.1 client.
 */
public record OAuthClient(
        String id,
        String clientName,
        List<String> redirectUris,
        String tokenEndpointAuthMethod,
        Instant createdAt) {

    public OAuthClient {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(clientName, "clientName");
        Objects.requireNonNull(redirectUris, "redirectUris");
        Objects.requireNonNull(tokenEndpointAuthMethod, "tokenEndpointAuthMethod");
        Objects.requireNonNull(createdAt, "createdAt");
        if (redirectUris.isEmpty()) {
            throw new DomainException("An OAuth client needs at least one redirect URI");
        }
        redirectUris = List.copyOf(redirectUris);
    }
}
