package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.ClientAddressResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.ProxyAssertionFilter;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitBuckets;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitResponseWriter;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitService;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec.PendingChallenge;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionInfo;
import dev.omatheusmesmo.ahem.application.port.PasswordHashBusyException;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.AppUserService.PasswordResult;
import dev.omatheusmesmo.ahem.application.security.PasskeyOrigin;
import dev.omatheusmesmo.ahem.application.security.PasskeyService;
import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import dev.omatheusmesmo.ahem.application.security.WebSessionService;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.DomainException;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.core.http.Cookie;
import io.vertx.ext.web.RoutingContext;

@RequestScoped
@Path("/ui")
public class UiLoginResource {

    private static final Duration CHALLENGE_TTL = Duration.ofMinutes(5);
    private static final long BUSY_RETRY_AFTER_SECONDS = 5L;

    private final Template login;
    private final Template loginTotp;
    private final Template loginPasskey;
    private final PasskeyService passkeys;
    private final PasskeyOrigin passkeyOrigin;
    private final AppUserService users;
    private final WebSessionCodec codec;
    private final WebSecurityConfig config;
    private final Clock clock;
    private final RoutingContext routingContext;
    private final RateLimitService limits;
    private final RateLimitResponseWriter writer;
    private final WebSessionService sessions;

    @Inject
    UiLoginResource(
            @Location("ui/login.html") Template login,
            @Location("ui/login-totp.html") Template loginTotp,
            @Location("ui/login-passkey.html") Template loginPasskey,
            PasskeyService passkeys,
            PasskeyOrigin passkeyOrigin,
            AppUserService users,
            WebSessionCodec codec,
            WebSecurityConfig config,
            Clock clock,
            RoutingContext routingContext,
            RateLimitService limits,
            RateLimitResponseWriter writer,
            WebSessionService sessions) {
        this.sessions = sessions;
        this.login = login;
        this.loginTotp = loginTotp;
        this.loginPasskey = loginPasskey;
        this.passkeys = passkeys;
        this.passkeyOrigin = passkeyOrigin;
        this.users = users;
        this.codec = codec;
        this.config = config;
        this.clock = clock;
        this.routingContext = routingContext;
        this.limits = limits;
        this.writer = writer;
    }

    @GET
    @Path("/login")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance loginPage(
            @QueryParam("error") String error,
            @QueryParam("expired") String expired,
            @QueryParam("rateLimited") String rateLimited,
            @QueryParam("lockdown") String lockdown) {
        return login.data(
                "showError", error != null,
                "showExpired", expired != null,
                "showRateLimited", rateLimited != null,
                "showLockdown", lockdown != null);
    }

    @POST
    @Path("/j_security_check")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response passwordLogin(
            @FormParam("j_username") String username,
            @FormParam("j_password") String password) {
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        char[] passwordChars = password == null ? new char[0] : password.toCharArray();
        PasswordResult result;
        try {
            result = users.verifyPassword(username, passwordChars, clientAddress,
                    ProxyAssertionFilter.identity(routingContext));
        } catch (PasswordHashBusyException busy) {
            return busyResponse(clientAddress);
        } finally {
            Arrays.fill(passwordChars, '\0');
        }
        return switch (result.outcome()) {
            case FAILED -> Response.status(Response.Status.FOUND)
                    .location(URI.create("/ui/login?error=1"))
                    .cookie(codec.clearChallengeCookie(secure))
                    .build();
            case TOTP_REQUIRED -> {
                Instant now = clock.instant();
                String redirectTo = savedRedirect();
                PendingChallenge challenge = new PendingChallenge(
                        UUID.randomUUID(), result.user().id(), now.plus(CHALLENGE_TTL), redirectTo);
                String encoded = codec.encodeChallenge(challenge);
                yield Response.status(Response.Status.FOUND)
                        .location(URI.create("/ui/login/totp"))
                        .cookie(codec.challengeCookie(encoded, secure, (int) CHALLENGE_TTL.toSeconds()))
                        .build();
            }
            case ENROLMENT_REQUIRED -> issueSession(result.user(), null, false, "/ui/security/totp", secure);
            case AUTHENTICATED -> issueSession(result.user(), null, false, safeRedirect(savedRedirect()), secure);
        };
    }

    private Response busyResponse(String clientAddress) {
        limits.auditRefusal(RateLimitBuckets.PASSWORD_HASH, "web", clientAddress);
        return Response.status(Response.Status.TOO_MANY_REQUESTS)
                .header("Retry-After", BUSY_RETRY_AFTER_SECONDS)
                .type(MediaType.TEXT_HTML)
                .entity(writer.uiPage(RateLimitBuckets.PASSWORD_HASH, BUSY_RETRY_AFTER_SECONDS))
                .build();
    }

    @GET
    @Path("/login/totp")
    @Produces(MediaType.TEXT_HTML)
    public Response totpPage(@QueryParam("error") String error) {
        Optional<PendingChallenge> challenge = validChallenge();
        if (challenge.isEmpty()) {
            return Response.status(Response.Status.FOUND).location(URI.create("/ui/login")).build();
        }
        boolean passkeyRefused = PasskeyAssertionForm.ERROR.equals(error);
        return Response.ok(loginTotp.data(
                "showError", error != null && !passkeyRefused,
                "showPasskeyError", passkeyRefused,
                "passkeyAvailable", passkeys.isAvailableTo(challenge.get().userId()),
                "passkeyOnly", passkeys.isPasskeyOnly(challenge.get().userId()))).build();
    }

    @POST
    @Path("/login/totp")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response verifyTotp(@FormParam("code") String code, @BeanParam PasskeyAssertionForm passkey) {
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        Optional<PendingChallenge> challengeOpt = validChallenge();
        if (challengeOpt.isEmpty()) {
            return Response.status(Response.Status.FOUND)
                    .location(URI.create("/ui/login"))
                    .cookie(codec.clearChallengeCookie(secure))
                    .build();
        }
        PendingChallenge challenge = challengeOpt.get();
        if (passkey.isStart()) {
            return passkeyPage(challenge);
        }
        Optional<AppUser> verified = passkey.isAnswer()
                ? users.verifyPasskeySecondFactor(challenge.userId(), passkey.answer(), clientAddress,
                        ProxyAssertionFilter.identity(routingContext))
                : users.verifySecondFactor(challenge.userId(), code, clientAddress,
                        ProxyAssertionFilter.identity(routingContext));
        if (verified.isEmpty()) {
            return secondFactorRefused(passkey.isAnswer() ? PasskeyAssertionForm.ERROR : "1");
        }
        return issueSession(verified.get(), clock.instant(), true, safeRedirect(challenge.redirectTo()), secure);
    }

    private static Response secondFactorRefused(String error) {
        return Response.status(Response.Status.FOUND)
                .location(URI.create("/ui/login/totp?error=" + error))
                .build();
    }

    private Response passkeyPage(PendingChallenge challenge) {
        String options;
        try {
            options = passkeys.assertionOptions(challenge.userId());
        } catch (DomainException refused) {
            return secondFactorRefused(PasskeyAssertionForm.ERROR);
        }
        return Response.ok(loginPasskey.data(
                "options", options,
                "passkeyOrigin", passkeyOrigin.configured().orElseThrow())).build();
    }

    private Response issueSession(
            AppUser user,
            Instant lastTotpVerifiedAt,
            boolean totpEnrolled,
            String destination,
            boolean secure) {
        Instant now = clock.instant();
        WebSessionInfo info = new WebSessionInfo(
                UUID.randomUUID(),
                user.id(),
                user.username(),
                user.sessionVersion(),
                now,
                now,
                lastTotpVerifiedAt,
                totpEnrolled);
        sessions.open(info.sessionId(), user, lastTotpVerifiedAt,
                ClientAddressResolver.resolve(routingContext.request()),
                routingContext.request().getHeader("User-Agent"));
        String encoded = codec.encodeSession(info);
        int maxAge = (int) Math.max(60L, config.session().absoluteTimeout().toSeconds());
        return Response.status(Response.Status.FOUND)
                .location(URI.create(destination))
                .cookie(
                        codec.sessionCookie(encoded, secure, maxAge),
                        codec.clearChallengeCookie(secure),
                        codec.clearRedirectCookie(secure))
                .build();
    }

    private Optional<PendingChallenge> validChallenge() {
        Cookie cookie = routingContext.request().getCookie(WebSessionCodec.CHALLENGE_COOKIE);
        if (cookie == null || cookie.getValue() == null || cookie.getValue().isBlank()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        return codec.decodeChallenge(cookie.getValue())
                .filter(challenge -> challenge.expiresAt().isAfter(now));
    }

    private String savedRedirect() {
        Cookie cookie = routingContext.request().getCookie(WebSessionCodec.REDIRECT_COOKIE);
        return cookie == null ? null : cookie.getValue();
    }

    private static String safeRedirect(String candidate) {
        String target = UiRedirectTargets.localTarget(candidate);
        if (target.startsWith("/ui/login") || target.startsWith("/ui/j_security_check")) {
            return UiRedirectTargets.DEFAULT_TARGET;
        }
        return target;
    }
}
