package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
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
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec.PendingEnrolment;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionInfo;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.AppUserService.TotpEnrolment;
import dev.omatheusmesmo.ahem.application.security.AppUserService.TotpEnrolmentConfirmation;
import dev.omatheusmesmo.ahem.application.security.ClientRateLimiter;
import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.core.http.Cookie;
import io.vertx.ext.web.RoutingContext;

@RequestScoped
@Path("/ui/security")
public class UiSecurityResource {

    private static final Duration ENROLMENT_TTL = Duration.ofMinutes(10);
    private static final String TOTP_PAGE = "/ui/security/totp";
    private static final String TOTP_CONFIRM_BUCKET = "totp-confirm";

    private final Template securityTemplate;
    private final Template totpEnrollTemplate;
    private final Template totpRecoveryTemplate;
    private final Template stepUpTemplate;
    private final AppUserService users;
    private final WebSessionCodec codec;
    private final WebSecurityConfig config;
    private final StepUpGuard stepUp;
    private final UiCsrf csrf;
    private final ClientRateLimiter rateLimiter;
    private final AuditService audit;
    private final Clock clock;
    private final RoutingContext routingContext;

    @Inject
    UiSecurityResource(
            @Location("ui/security.html") Template securityTemplate,
            @Location("ui/totp-enroll.html") Template totpEnrollTemplate,
            @Location("ui/totp-recovery-codes.html") Template totpRecoveryTemplate,
            @Location("ui/step-up.html") Template stepUpTemplate,
            AppUserService users,
            WebSessionCodec codec,
            WebSecurityConfig config,
            StepUpGuard stepUp,
            UiCsrf csrf,
            ClientRateLimiter rateLimiter,
            AuditService audit,
            Clock clock,
            RoutingContext routingContext) {
        this.securityTemplate = securityTemplate;
        this.totpEnrollTemplate = totpEnrollTemplate;
        this.totpRecoveryTemplate = totpRecoveryTemplate;
        this.stepUpTemplate = stepUpTemplate;
        this.users = users;
        this.codec = codec;
        this.config = config;
        this.stepUp = stepUp;
        this.csrf = csrf;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
        this.clock = clock;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(@QueryParam("flash") String flash) {
        WebSessionInfo session = stepUp.currentSession();
        TemplateInstance rendered = securityTemplate
                .data("active", "security")
                .data("flash", flash == null || flash.isBlank() ? null : flash)
                .data("username", session == null ? "" : session.username())
                .data("totpEnabled", session != null && session.totpEnrolled())
                .data("stepUpFresh", stepUp.isWebStepUpFresh())
                .data("lastTotpVerifiedAt", session == null ? null : session.lastTotpVerifiedAt());
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @GET
    @Path("/totp")
    @Produces(MediaType.TEXT_HTML)
    public Response enrollPage(@QueryParam("error") String error) {
        WebSessionInfo session = stepUp.currentSession();
        Optional<PendingEnrolment> pending = currentPending(session);
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        if (pending.isEmpty() && !session.totpEnrolled()) {
            PendingEnrolment created = newPending(session);
            return Response.ok(enrolmentPage(session, created, error))
                    .cookie(codec.pendingEnrolmentCookie(codec.encodePendingEnrolment(created), secure,
                            maxAgeSeconds()))
                    .build();
        }
        return Response.ok(enrolmentPage(session, pending.orElse(null), error)).build();
    }

    @POST
    @Path("/totp/replace")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response startReplacement(@FormParam("csrf-token") String csrfToken) {
        if (!csrf.valid(routingContext, csrfToken)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        WebSessionInfo session = stepUp.currentSession();
        if (!stepUp.isWebStepUpFresh()) {
            return redirectToStepUp(TOTP_PAGE);
        }
        PendingEnrolment pending = newPending(session);
        if (session.totpEnrolled()) {
            users.recordTotpReplacementStarted(session.userId(), ClientAddressResolver.resolve(routingContext.request()));
        }
        return Response.seeOther(URI.create(TOTP_PAGE))
                .cookie(codec.pendingEnrolmentCookie(codec.encodePendingEnrolment(pending),
                        WebSessionCodec.isSecureRequest(routingContext), maxAgeSeconds()))
                .build();
    }

    @POST
    @Path("/totp/confirm")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public Response confirmEnrolment(
            @FormParam("code") String code,
            @FormParam("csrf-token") String csrfToken) {
        if (!csrf.valid(routingContext, csrfToken)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        WebSessionInfo session = stepUp.currentSession();
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        Optional<PendingEnrolment> pending = currentPending(session);
        if (pending.isEmpty()) {
            return Response.seeOther(URI.create(TOTP_PAGE)).build();
        }
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        if (!rateLimiter.tryAcquire(TOTP_CONFIRM_BUCKET, session.userId().toString(),
                config.rateLimit().totpConfirmPerMinute())) {
            audit.record(session.username(), "web", "RATE_LIMITED", TOTP_PAGE + "/confirm", "DENIED", clientAddress);
            return Response.status(429)
                    .header("Retry-After", "60")
                    .type(MediaType.TEXT_PLAIN)
                    .entity("Too many confirmation attempts. Try again later.")
                    .build();
        }
        if (!stepUp.isWebStepUpFresh()) {
            return redirectToStepUp(TOTP_PAGE);
        }
        byte[] secret = pending.get().secret();
        Optional<TotpEnrolmentConfirmation> confirmed;
        try {
            confirmed = users.confirmTotpEnrolment(session.userId(), secret, code, clientAddress);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
        if (confirmed.isEmpty()) {
            return Response.seeOther(URI.create(TOTP_PAGE + "?error=1")).build();
        }
        Instant now = clock.instant();
        String refreshed = codec.encodeSession(session.withTotpReplaced(confirmed.get().sessionVersion(), now));
        int maxAge = (int) Math.max(60L, config.session().absoluteTimeout().toSeconds());
        String flash = session.totpEnrolled()
                ? "Authenticator replaced. Other sessions were signed out."
                : "Two-factor authentication is now enabled.";
        TemplateInstance rendered = totpRecoveryTemplate
                .data("active", "security")
                .data("flash", flash)
                .data("recoveryCodes", confirmed.get().recoveryCodes());
        return Response.ok(UiTemplateSupport.withCsrf(rendered, routingContext, csrf))
                .cookie(codec.sessionCookie(refreshed, secure, maxAge), codec.clearPendingEnrolmentCookie(secure))
                .build();
    }

    @GET
    @Path("/step-up")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance stepUpPage(
            @QueryParam("returnTo") String returnTo,
            @QueryParam("error") String error) {
        TemplateInstance rendered = stepUpTemplate
                .data("active", "security")
                .data("flash", null)
                .data("showError", error != null)
                .data("returnTo", safeStepUpTarget(returnTo));
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @POST
    @Path("/step-up")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response verifyStepUp(
            @FormParam("code") String code,
            @FormParam("returnTo") String returnTo,
            @FormParam("csrf-token") String csrfToken) {
        if (!csrf.valid(routingContext, csrfToken)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        WebSessionInfo session = stepUp.currentSession();
        String safeTarget = safeStepUpTarget(returnTo);
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        boolean verified = users.verifyWebStepUpCode(session.userId(), code, session.username(), clientAddress);
        if (!verified) {
            return Response.seeOther(URI.create("/ui/security/step-up?error=1&returnTo="
                    + URLEncoder.encode(safeTarget, StandardCharsets.UTF_8))).build();
        }
        Instant now = clock.instant();
        String refreshed = codec.encodeSession(session.withTotpVerified(now, session.totpEnrolled()));
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        int maxAge = (int) Math.max(60L, config.session().absoluteTimeout().toSeconds());
        return Response.seeOther(URI.create(safeTarget))
                .cookie(codec.sessionCookie(refreshed, secure, maxAge))
                .build();
    }

    @POST
    @Path("/sign-out-everywhere")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response signOutEverywhere(@FormParam("csrf-token") String csrfToken) {
        if (!csrf.valid(routingContext, csrfToken)) {
            return UiWebFlash.redirect("/ui/error?message=Invalid%20request", null);
        }
        WebSessionInfo session = stepUp.currentSession();
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        users.signOutEverywhere(session.userId(), session.username(), clientAddress);
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        return Response.seeOther(URI.create("/ui/login"))
                .cookie(codec.clearSessionCookie(secure), codec.clearChallengeCookie(secure))
                .build();
    }

    private TemplateInstance enrolmentPage(WebSessionInfo session, PendingEnrolment pending, String error) {
        TotpEnrolment enrolment = pending == null ? null
                : users.describeTotpEnrolment(session.username(), pending.secret());
        TemplateInstance rendered = totpEnrollTemplate
                .data("active", "security")
                .data("flash", null)
                .data("showError", error != null)
                .data("enrolled", session.totpEnrolled())
                .data("pending", pending != null)
                .data("base32Secret", enrolment == null ? "" : enrolment.base32Secret())
                .data("qrSvg", enrolment == null ? "" : enrolment.qrSvg())
                .data("required", config.totp().required());
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    private PendingEnrolment newPending(WebSessionInfo session) {
        byte[] secret = users.newTotpSecret();
        return new PendingEnrolment(session.userId(), clock.instant().plus(ENROLMENT_TTL), secret,
                session.sessionVersion());
    }

    private Optional<PendingEnrolment> currentPending(WebSessionInfo session) {
        Cookie cookie = routingContext.request().getCookie(WebSessionCodec.PENDING_ENROLMENT_COOKIE);
        if (cookie == null || cookie.getValue() == null || cookie.getValue().isBlank()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        return codec.decodePendingEnrolment(cookie.getValue())
                .filter(pending -> pending.userId().equals(session.userId()))
                .filter(pending -> pending.sessionVersion() == session.sessionVersion())
                .filter(pending -> pending.expiresAt().isAfter(now));
    }

    private int maxAgeSeconds() {
        return (int) ENROLMENT_TTL.toSeconds();
    }

    static Response redirectToStepUp(String returnTo) {
        return Response.seeOther(URI.create(stepUpUrl(returnTo))).build();
    }

    static String stepUpUrl(String returnTo) {
        return "/ui/security/step-up?returnTo="
                + URLEncoder.encode(safeReturnTo(returnTo), StandardCharsets.UTF_8);
    }

    static String oauthStepUpUrl(String returnTo) {
        String safe = safeOAuthAuthorizeReturnTo(returnTo);
        if (safe == null) {
            return stepUpUrl("/ui/dashboard");
        }
        return "/ui/security/step-up?returnTo="
                + URLEncoder.encode(safe, StandardCharsets.UTF_8);
    }

    static String safeOAuthAuthorizeReturnTo(String candidate) {
        if (candidate == null || !candidate.startsWith("/oauth/authorize?")) {
            return null;
        }
        if (candidate.startsWith("//") || candidate.contains("\\") || hasControlCharacter(candidate)) {
            return null;
        }
        return candidate;
    }

    private static String safeStepUpTarget(String candidate) {
        if (candidate != null && candidate.startsWith("/oauth/authorize")) {
            String safe = safeOAuthAuthorizeReturnTo(candidate);
            return safe == null ? "/ui/dashboard" : safe;
        }
        return safeReturnTo(candidate);
    }

    private static String safeReturnTo(String candidate) {
        if (candidate == null || candidate.isBlank() || !candidate.startsWith("/") || candidate.startsWith("//")) {
            return "/ui/dashboard";
        }
        if (candidate.contains("\\") || hasControlCharacter(candidate)) {
            return "/ui/dashboard";
        }
        return candidate;
    }

    private static boolean hasControlCharacter(String candidate) {
        return candidate.chars().anyMatch(character -> character < 0x20 || character == 0x7F);
    }
}
