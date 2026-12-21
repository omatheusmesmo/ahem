package dev.omatheusmesmo.ahem.adapter.in.security;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.Role;
import io.quarkus.security.identity.AuthenticationRequestContext;
import io.quarkus.security.identity.IdentityProvider;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import io.smallrye.mutiny.Uni;

/**
 * Validates the encrypted {@code ahem-session} cookie against idle/absolute timeouts and the
 * persisted {@code app_user.session_version}.
 */
@ApplicationScoped
public class WebSessionIdentityProvider implements IdentityProvider<WebSessionAuthenticationRequest> {

    public static final String SESSION_INFO_ATTRIBUTE = "ahem.web-session";

    private final WebSessionCodec codec;
    private final AppUserService users;
    private final WebSecurityConfig config;
    private final Clock clock;

    public WebSessionIdentityProvider(
            WebSessionCodec codec,
            AppUserService users,
            WebSecurityConfig config,
            Clock clock) {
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
        return context.runBlocking(() -> {
            Optional<AppUser> userOpt = users.findById(info.userId());
            if (userOpt.isEmpty()) {
                return null;
            }
            AppUser user = userOpt.get();
            if (user.sessionVersion() != info.sessionVersion()) {
                return null;
            }
            WebSessionInfo hydrated = new WebSessionInfo(
                    info.sessionId(),
                    user.id(),
                    user.username(),
                    user.sessionVersion(),
                    info.createdAt(),
                    info.lastActiveAt(),
                    info.lastTotpVerifiedAt(),
                    user.totpEnabled());
            QuarkusSecurityIdentity.Builder builder = QuarkusSecurityIdentity.builder()
                    .setPrincipal(new QuarkusPrincipal(user.username()))
                    .addAttribute(SESSION_INFO_ATTRIBUTE, hydrated);
            Role.ADMIN.implied().stream().map(Role::roleName).forEach(builder::addRole);
            return builder.build();
        });
    }

    private boolean isExpired(WebSessionInfo info, Instant now) {
        if (info.createdAt().plus(config.session().absoluteTimeout()).isBefore(now)) {
            return true;
        }
        return info.lastActiveAt().plus(config.session().idleTimeout()).isBefore(now);
    }
}
