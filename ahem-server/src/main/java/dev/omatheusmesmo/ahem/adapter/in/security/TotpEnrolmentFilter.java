package dev.omatheusmesmo.ahem.adapter.in.security;

import java.net.URI;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Response;

import org.jboss.resteasy.reactive.server.ServerRequestFilter;

import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import io.quarkus.security.identity.SecurityIdentity;

/**
 * Blocks access to web UI and OAuth authorization pages when TOTP is required and the signed-in
 * user has not completed enrolment yet.
 */
@ApplicationScoped
public class TotpEnrolmentFilter {

    private final WebSecurityConfig config;
    private final SecurityIdentity identity;

    public TotpEnrolmentFilter(WebSecurityConfig config, SecurityIdentity identity) {
        this.config = config;
        this.identity = identity;
    }

    @ServerRequestFilter
    public Response enforceTotpEnrolment(ContainerRequestContext requestContext) {
        if (!config.totp().required() || identity == null || identity.isAnonymous()) {
            return null;
        }
        WebSessionInfo session = identity.getAttribute(WebSessionIdentityProvider.SESSION_INFO_ATTRIBUTE);
        if (session == null || session.totpEnrolled()) {
            return null;
        }
        String path = normalize(requestContext.getUriInfo().getPath());
        if (isAllowedDuringEnrolment(path)) {
            return null;
        }
        if (path.startsWith("/ui/") || path.equals("/ui") || path.equals("/oauth/authorize")) {
            return Response.status(Response.Status.FOUND).location(URI.create("/ui/security/totp")).build();
        }
        return null;
    }

    private static boolean isAllowedDuringEnrolment(String path) {
        return path.equals("/ui/security/totp")
                || path.equals("/ui/security/totp/confirm")
                || path.equals("/ui/logout")
                || path.equals("/ui/login")
                || path.equals("/ui/login/totp")
                || path.equals("/ui/j_security_check")
                || path.equals("/ui/error")
                || path.equals("/ui/session-expired")
                || path.equals("/ui/invitation")
                || path.equals("/ui/invitation/confirm")
                || path.startsWith("/ui/assets/");
    }

    private static String normalize(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return "/";
        }
        return rawPath.startsWith("/") ? rawPath : "/" + rawPath;
    }
}
