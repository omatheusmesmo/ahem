package io.github.omatheusmesmo.ahem.application.security;

import io.github.omatheusmesmo.ahem.domain.ApiKey;

/**
 * A new API key together with its secret, which exists only in this object: it is returned to the
 * caller once and never stored.
 */
public record CreatedApiKey(ApiKey apiKey, String secret) {

    @Override
    public String toString() {
        return "CreatedApiKey[apiKey=" + apiKey.id() + ", secret=***]";
    }
}
