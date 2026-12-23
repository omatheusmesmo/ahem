package dev.omatheusmesmo.ahem.adapter.in.security;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import dev.omatheusmesmo.ahem.application.security.WebSessionService;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.WebSession;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.IdentityProvider;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.quarkus.vertx.http.runtime.security.HttpSecurityUtils;
import io.smallrye.mutiny.Uni;

/**
 * Validates the encrypted {@code ahem-session} cookie against idle/absolute timeouts, the persisted
 * {@code app_user.session_version} and the server side session, which holds the revocation and the second factor
 * verification.
 */
@ApplicationScoped
public class WebSessionIdentityProvider implements IdentityProvider<WebSessionAuthenticationRequest> {

    public static final String SESSION_INFO_ATTRIBUTE = "ahem.web-session";

    private final OwnerScope ownerScope;

    private final WebSessionCodec codec;
    private final AppUserService users;
    private final WebSecurityConfig config;
    private final Clock clock;
    private final WebSessionService sessions;

    public WebSessionIdentityProvider(
            WebSessionCodec codec,
            AppUserService users,
            WebSecurityConfig config,
            Clock clock,
            WebSessionService sessions,
            OwnerScope ownerScope) {
        this.ownerScope = ownerScope;
        this.sessions = sessions;
        this.codec = codec;
        this.users = users;
        this.config = config;
        this.clock = clock;
    }

    @Override
    public Class<WebSessionAuthenticationRequest> getRequestType() {
        return WebSessionAuthenticationRequest.class;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(
            WebSessionAuthenticationRequest request,
            AuthenticationRequestContext context) {
        Optional<WebSessionInfo> decoded = codec.decodeSession(request.cookieValue());
        if (decoded.isEmpty()) {
            return Uni.createFrom().nullItem();
        }
        WebSessionInfo info = decoded.get();
        Instant now = clock.instant();
        if (isExpired(info, now)) {
            return Uni.createFrom().nullItem();
        }
        String clientAddress = ClientAddressResolver
                .resolve(HttpSecurityUtils.getRoutingContextAttribute(request).request());
        return context.runBlocking(() -> ownerScope.actingAs(info.userId(),
                () -> identityOf(info, clientAddress)));
    }

    private SecurityIdentity identityOf(WebSessionInfo info, String clientAddress) {
        Optional<AppUser> userOpt = users.findById(info.userId());
        if (userOpt.isEmpty()) {
            return null;
        }
        AppUser user = userOpt.get();
        if (!user.isActive() || user.sessionVersion() != info.sessionVersion()) {
            return null;
        }
        Optional<WebSession> session = sessions.resume(info.sessionId(), user, clientAddress);
        if (session.isEmpty()) {
            return null;
        }
        WebSessionInfo hydrated = new WebSessionInfo(
                info.sessionId(),
                user.id(),
                user.username(),
                user.sessionVersion(),
                info.createdAt(),
                info.lastActiveAt(),
                session.get().stepUpAt(),
                user.totpEnabled());
        QuarkusSecurityIdentity.Builder builder = QuarkusSecurityIdentity.builder()
                .setPrincipal(new QuarkusPrincipal(user.username()))
                .addAttribute(SESSION_INFO_ATTRIBUTE, hydrated);
        Identities.apply(builder, user, Role.ADMIN.implied());
        return builder.build();
    }

    private boolean isExpired(WebSessionInfo info, Instant now) {
        if (info.createdAt().plus(config.session().absoluteTimeout()).isBefore(now)) {
            return true;
        }
        return info.lastActiveAt().plus(config.session().idleTimeout()).isBefore(now);
    }
}
