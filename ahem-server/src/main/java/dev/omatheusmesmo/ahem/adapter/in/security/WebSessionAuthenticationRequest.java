package dev.omatheusmesmo.ahem.adapter.in.security;

import io.quarkus.security.identity.request.BaseAuthenticationRequest;

/**
 * Authentication request carrying the encrypted {@code ahem-session} cookie value.
 */
public class WebSessionAuthenticationRequest extends BaseAuthenticationRequest {

    private final String cookieValue;

    public WebSessionAuthenticationRequest(String cookieValue) {
        this.cookieValue = cookieValue;
    }

    public String cookieValue() {
        return cookieValue;
    }
}
