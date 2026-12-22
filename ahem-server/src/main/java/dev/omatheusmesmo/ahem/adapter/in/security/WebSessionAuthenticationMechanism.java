package dev.omatheusmesmo.ahem.adapter.in.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import io.quarkus.security.AuthenticationFailedException;
import io.quarkus.security.identity.IdentityProviderManager;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.AuthenticationRequest;
import io.quarkus.vertx.http.runtime.security.ChallengeData;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.HttpCredentialTransport;
import io.quarkus.vertx.http.runtime.security.HttpSecurityUtils;
import io.smallrye.mutiny.Uni;
import io.vertx.core.http.Cookie;
import io.vertx.core.http.CookieSameSite;
import io.vertx.core.http.HttpHeaders;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.RoutingContext;

/**
 * Web UI cookie session authentication mechanism registered under the {@code form} scheme.
 * <p>
 * Replaces the form authentication of Quarkus, which cannot end a session on the server. Requested upstream in
 * <a href="https://github.com/quarkusio/quarkus/issues/59568">quarkusio/quarkus#59568</a>.
 */
@ApplicationScoped
public class WebSessionAuthenticationMechanism implements HttpAuthenticationMechanism {

    public static final String SCHEME = "form";
    private static final String EXPIRED_FLAG = "ahem.web-session.expired";

    private final WebSessionCodec codec;
    private final WebSecurityConfig config;
    private final Clock clock;

    public WebSessionAuthenticationMechanism(WebSessionCodec codec, WebSecurityConfig config, Clock clock) {
        this.codec = codec;
        this.config = config;
        this.clock = clock;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(RoutingContext context, IdentityProviderManager identityProviders) {
        Cookie cookie = context.request().getCookie(WebSessionCodec.SESSION_COOKIE);
        if (cookie == null || cookie.getValue() == null || cookie.getValue().isBlank()) {
            return Uni.createFrom().nullItem();
        }
        WebSessionAuthenticationRequest request = new WebSessionAuthenticationRequest(cookie.getValue());
        HttpSecurityUtils.setRoutingContextAttribute(request, context);
        return identityProviders.authenticate(request)
                .onFailure(AuthenticationFailedException.class).recoverWithNull()
                .onItem().invoke(identity -> {
                    if (identity == null) {
                        context.put(EXPIRED_FLAG, Boolean.TRUE);
                        clearSessionCookieUnlessReplaced(context);
                        return;
                    }
                    WebSessionInfo info = identity.getAttribute(WebSessionIdentityProvider.SESSION_INFO_ATTRIBUTE);
                    if (info != null) {
                        maybeSlideIdleTimeout(context, info);
                    }
                });
    }

    @Override
    public Uni<ChallengeData> getChallenge(RoutingContext context) {
        return Uni.createFrom().item(new ChallengeData(302, "Location", loginLocation(context)));
    }

    @Override
    public Uni<Boolean> sendChallenge(RoutingContext context) {
        if (context.request().method() == HttpMethod.GET) {
            String uri = context.request().uri();
            if (uri != null && uri.startsWith("/") && !uri.startsWith("//") && !uri.startsWith("/ui/login")) {
                Cookie redirect = Cookie.cookie(WebSessionCodec.REDIRECT_COOKIE, uri)
                        .setPath("/")
                        .setHttpOnly(true)
                        .setSecure(WebSessionCodec.isSecureRequest(context))
                        .setSameSite(CookieSameSite.STRICT)
                        .setMaxAge(300);
                context.response().addCookie(redirect);
            }
        }
        context.response().setStatusCode(302).putHeader("Location", loginLocation(context)).end();
        return Uni.createFrom().item(true);
    }

    @Override
    public Set<Class<? extends AuthenticationRequest>> getCredentialTypes() {
        return Set.of(WebSessionAuthenticationRequest.class);
    }

    @Override
    public Uni<HttpCredentialTransport> getCredentialTransport(RoutingContext context) {
        return Uni.createFrom().item(
                new HttpCredentialTransport(HttpCredentialTransport.Type.COOKIE, WebSessionCodec.SESSION_COOKIE,
                        SCHEME));
    }

    private void maybeSlideIdleTimeout(RoutingContext context, WebSessionInfo info) {
        Instant now = clock.instant();
        Duration halfIdle = config.session().idleTimeout().dividedBy(2);
        if (halfIdle.isZero() || halfIdle.isNegative() || !now.isAfter(info.lastActiveAt().plus(halfIdle))) {
            return;
        }
        String refreshed = codec.encodeSession(info.withLastActiveAt(now));
        long maxAge = Math.max(60L, config.session().absoluteTimeout().toSeconds());
        Cookie cookie = Cookie.cookie(WebSessionCodec.SESSION_COOKIE, refreshed)
                .setPath("/")
                .setHttpOnly(true)
                .setSecure(WebSessionCodec.isSecureRequest(context))
                .setSameSite(CookieSameSite.STRICT)
                .setMaxAge(maxAge);
        context.response().addCookie(cookie);
    }

    /**
     * Removes the cookie when the response is written, unless the request has issued a new session by then: a
     * cookie added now would be sent after the new one and undo the sign-in.
     */
    private static void clearSessionCookieUnlessReplaced(RoutingContext context) {
        context.addHeadersEndHandler(ignored -> {
            if (!issuesSessionCookie(context)) {
                clearSessionCookie(context);
            }
        });
    }

    private static boolean issuesSessionCookie(RoutingContext context) {
        return context.response().headers().getAll(HttpHeaders.SET_COOKIE).stream()
                .anyMatch(header -> header.startsWith(WebSessionCodec.SESSION_COOKIE + "="));
    }

    private static void clearSessionCookie(RoutingContext context) {
        Cookie expired = Cookie.cookie(WebSessionCodec.SESSION_COOKIE, "")
                .setPath("/")
                .setHttpOnly(true)
                .setSecure(WebSessionCodec.isSecureRequest(context))
                .setSameSite(CookieSameSite.STRICT)
                .setMaxAge(0);
        context.response().addCookie(expired);
    }

    private static String loginLocation(RoutingContext context) {
        return Boolean.TRUE.equals(context.get(EXPIRED_FLAG)) ? "/ui/login?expired=1" : "/ui/login";
    }
}
