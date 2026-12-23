package dev.omatheusmesmo.ahem.adapter.out.webauthn;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import io.quarkus.security.webauthn.WebAuthnRunTimeConfig;
import io.quarkus.vertx.http.runtime.filters.Filters;
import io.vertx.ext.web.RoutingContext;

/**
 * Takes the login cookie of the WebAuthn extension out of every request before authentication. Ahem never issues
 * it, but the extension always registers the mechanism that reads it and seals it with the same key as its
 * challenge cookie, with nothing that tells the two apart: a challenge cookie sent back under the login cookie name
 * would become an identity. The mechanism cannot be removed, since the programmatic API uses it (ADR 0007).
 */
@ApplicationScoped
public class ExtensionLoginCookieFilter {

    /** Before authentication, and before anything that could look at an identity. */
    private static final int PRIORITY = 2000;

    private final String cookieName;

    public ExtensionLoginCookieFilter(WebAuthnRunTimeConfig config) {
        this.cookieName = config.cookieName();
    }

    void register(@Observes Filters filters) {
        filters.register(this::drop, PRIORITY);
    }

    private void drop(RoutingContext context) {
        context.response().removeCookies(cookieName, false);
        context.next();
    }
}
