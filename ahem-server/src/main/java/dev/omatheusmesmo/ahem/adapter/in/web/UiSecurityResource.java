package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.ClientAddressResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitBuckets;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitResponseWriter;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitService;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec.PendingEnrolment;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionInfo;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.PasswordHashBusyException;
import dev.omatheusmesmo.ahem.application.port.WebSessionRepository;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.AppUserService.TotpEnrolment;
import dev.omatheusmesmo.ahem.application.security.AppUserService.TotpEnrolmentConfirmation;
import dev.omatheusmesmo.ahem.application.security.LockdownService;
import dev.omatheusmesmo.ahem.application.security.PasskeyOrigin;
import dev.omatheusmesmo.ahem.application.security.PasskeyService;
import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import dev.omatheusmesmo.ahem.application.security.WebSessionService;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.PasskeyTransport;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.vertx.core.http.Cookie;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.READER)
@RequestScoped
@Path("/ui/security")
public class UiSecurityResource {

    private static final Duration ENROLMENT_TTL = Duration.ofMinutes(10);
    private static final String TOTP_PAGE = "/ui/security/totp";
    private static final String STEP_UP_PATH = "/ui/security/step-up";
    private static final String LOGIN_PAGE = "/ui/login";
    private static final String SECURITY_PAGE = "/ui/security";
    private static final int SESSIONS_PER_PAGE = 50;
    private static final int MAX_PAGE = 100_000;

    private final Template securityTemplate;
    private final Template totpEnrollTemplate;
    private final Template totpRecoveryTemplate;
    private final Template stepUpTemplate;
    private final Template stepUpPasskeyTemplate;
    private final AppUserService users;
    private final WebSessionCodec codec;
    private final WebSecurityConfig config;
    private final StepUpGuard stepUp;
    private final UiCsrf csrf;
    private final RateLimitService limits;
    private final RateLimitResponseWriter writer;
    private final AuditService audit;
    private final Clock clock;
    private final RoutingContext routingContext;
    private final LockdownService lockdown;
    private final WebSessionService sessions;
    private final PasskeyService passkeys;
    private final PasskeyOrigin passkeyOrigin;
    private final PasswordHashBusyPage busyPage;

    @Inject
    UiSecurityResource(
            @Location("ui/security.html") Template securityTemplate,
            @Location("ui/totp-enroll.html") Template totpEnrollTemplate,
            @Location("ui/totp-recovery-codes.html") Template totpRecoveryTemplate,
            @Location("ui/step-up.html") Template stepUpTemplate,
            @Location("ui/step-up-passkey.html") Template stepUpPasskeyTemplate,
            AppUserService users,
            WebSessionCodec codec,
            WebSecurityConfig config,
            StepUpGuard stepUp,
            UiCsrf csrf,
            RateLimitService limits,
            RateLimitResponseWriter writer,
            AuditService audit,
            Clock clock,
            RoutingContext routingContext,
            LockdownService lockdown,
            WebSessionService sessions,
            PasskeyService passkeys,
            PasskeyOrigin passkeyOrigin,
            PasswordHashBusyPage busyPage) {
        this.busyPage = busyPage;
        this.passkeys = passkeys;
        this.passkeyOrigin = passkeyOrigin;
        this.sessions = sessions;
        this.securityTemplate = securityTemplate;
        this.totpEnrollTemplate = totpEnrollTemplate;
        this.totpRecoveryTemplate = totpRecoveryTemplate;
        this.stepUpTemplate = stepUpTemplate;
        this.stepUpPasskeyTemplate = stepUpPasskeyTemplate;
        this.users = users;
        this.codec = codec;
        this.config = config;
        this.stepUp = stepUp;
        this.csrf = csrf;
        this.limits = limits;
        this.writer = writer;
        this.audit = audit;
        this.clock = clock;
        this.routingContext = routingContext;
        this.lockdown = lockdown;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(@QueryParam("flash") String flash,
            @QueryParam("page") @DefaultValue("0") @Min(0) @Max(MAX_PAGE) int page) {
        WebSessionInfo session = stepUp.currentSession();
        List<SessionRow> rows = session == null ? List.of() : sessionRows(session, page);
        TemplateInstance rendered = securityTemplate
                .data("active", "security")
                .data("flash", UiNotice.text(flash))
                .data("username", session == null ? "" : session.username())
                .data("totpEnabled", session != null && session.totpEnrolled())
                .data("stepUpFresh", stepUp.isWebStepUpFresh())
                .data("lockedDown", lockdown.current().active())
                .data("passkeys", session == null ? List.of() : passkeyRows(session.userId()))
                .data("passkeyOrigin", passkeyOrigin.configured().orElse(null))
                .data("passkeyOnly", session != null && passkeys.isPasskeyOnly(session.userId()))
                .data("passkeyUsable", session != null && passkeys.isAvailableTo(session.userId()))
                .data("recoveryCodesLeft", session == null ? 0 : passkeys.unusedRecoveryCodes(session.userId()))
                .data("sessions", rows)
                .data("hasNewer", page > 0)
                .data("newerPage", page > 0 ? page - 1 : 0)
                .data("hasOlder", page < MAX_PAGE && rows.size() == SESSIONS_PER_PAGE)
                .data("olderPage", page < MAX_PAGE ? page + 1 : MAX_PAGE)
                .data("lastTotpVerifiedAt", session == null ? null : session.lastTotpVerifiedAt());
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @POST
    @Path("/sessions/{id}/sign-out")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response signOutSession(@PathParam("id") UUID id, @FormParam("csrf-token") String csrfToken) {
        csrf.require(routingContext, csrfToken);
        WebSessionInfo session = stepUp.currentSession();
        if (session == null) {
            return redirectToLogin();
        }
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        boolean current = sessions.isCurrent(id, session.sessionId());
        if (!current && !stepUp.isWebStepUpFresh()) {
            return redirectToStepUp(SECURITY_PAGE);
        }
        sessions.revokeOwn(session.userId(), id, session.username(), clientAddress);
        if (!current) {
            return UiWebFlash.redirect(SECURITY_PAGE, UiNotice.SESSION_SIGNED_OUT);
        }
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        return Response.seeOther(URI.create(LOGIN_PAGE))
                .cookie(codec.clearSessionCookie(secure), codec.clearChallengeCookie(secure))
                .build();
    }

    private List<SessionRow> sessionRows(WebSessionInfo current, int page) {
        return sessions.list(Optional.of(current.userId()), new PageRequest(page, SESSIONS_PER_PAGE)).stream()
                .map(WebSessionRepository.Listed::session)
                .map(row -> new SessionRow(row.id(), sessions.isSessionOf(row, current.sessionId()),
                        row.createdAt(), row.lastSeenAt(), row.signInAddress(), row.lastSeenAddress(),
                        row.userAgent()))
                .toList();
    }

    private List<PasskeyRow> passkeyRows(UUID userId) {
        Optional<String> host = passkeyOrigin.relyingPartyId();
        return passkeys.list(userId).stream()
                .map(passkey -> new PasskeyRow(passkey.id(), passkey.label(), passkey.relyingPartyId(),
                        passkey.transports().stream().sorted().map(PasskeyTransport::wireName)
                                .collect(Collectors.joining(", ")),
                        passkey.createdAt(), passkey.lastUsedAt(),
                        host.filter(current -> !current.equals(passkey.relyingPartyId())).isPresent()))
                .toList();
    }

    @GET
    @Path("/totp")
    @Produces(MediaType.TEXT_HTML)
    public Response enrollPage(@QueryParam("error") String error) {
        WebSessionInfo session = stepUp.currentSession();
        if (session == null) {
            return redirectToLogin();
        }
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
        csrf.require(routingContext, csrfToken);
        WebSessionInfo session = stepUp.currentSession();
        if (session == null) {
            return redirectToLogin();
        }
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
        csrf.require(routingContext, csrfToken);
        WebSessionInfo session = stepUp.currentSession();
        if (session == null) {
            return redirectToLogin();
        }
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        Optional<PendingEnrolment> pending = currentPending(session);
        if (pending.isEmpty()) {
            return Response.seeOther(URI.create(TOTP_PAGE)).build();
        }
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        long retryAfterSeconds = limits.consume(RateLimitBuckets.TOTP_CONFIRM, session.userId().toString());
        if (retryAfterSeconds > 0) {
            limits.auditRefusal(RateLimitBuckets.TOTP_CONFIRM, session.username(), "web", clientAddress);
            return Response.status(429)
                    .header("Retry-After", retryAfterSeconds)
                    .type(MediaType.TEXT_HTML)
                    .entity(writer.uiMessagePage("Too many confirmation attempts. Wait before trying again.",
                            retryAfterSeconds))
                    .build();
        }
        if (!stepUp.isWebStepUpFresh()) {
            return redirectToStepUp(TOTP_PAGE);
        }
        byte[] secret = pending.get().secret();
        Optional<TotpEnrolmentConfirmation> confirmed;
        try {
            confirmed = users.confirmTotpEnrolment(session.userId(), secret, code, clientAddress);
        } catch (PasswordHashBusyException busy) {
            return busyPage.response(clientAddress);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
        if (confirmed.isEmpty()) {
            return Response.seeOther(URI.create(TOTP_PAGE + "?error=1")).build();
        }
        sessions.carryOver(session.sessionId(), confirmed.get().sessionVersion(), clientAddress);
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
        WebSessionInfo session = stepUp.currentSession();
        boolean passkeyRefused = PasskeyAssertionForm.ERROR.equals(error);
        TemplateInstance rendered = stepUpTemplate
                .data("active", "security")
                .data("flash", null)
                .data("showError", error != null && !passkeyRefused)
                .data("showPasskeyError", passkeyRefused)
                .data("passkeyAvailable", session != null && passkeys.isAvailableTo(session.userId()))
                .data("passkeyOnly", session != null && passkeys.isPasskeyOnly(session.userId()))
                .data("returnTo", safeLocalPath(returnTo));
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @POST
    @Path("/step-up")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response verifyStepUp(
            @FormParam("code") String code,
            @FormParam("returnTo") String returnTo,
            @FormParam("csrf-token") String csrfToken,
            @BeanParam PasskeyAssertionForm passkey) {
        csrf.require(routingContext, csrfToken);
        WebSessionInfo session = stepUp.currentSession();
        if (session == null) {
            return redirectToLogin();
        }
        String safeTarget = safeLocalPath(returnTo);
        if (passkey.isStart()) {
            return passkeyStepUpPage(session, safeTarget);
        }
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        boolean verified = passkey.isAnswer()
                ? users.verifyWebPasskeyStepUp(session.userId(), passkey.answer(), session.username(), clientAddress)
                : users.verifyWebStepUpCode(session.userId(), code, session.username(), clientAddress);
        if (!verified) {
            return stepUpRefused(passkey.isAnswer() ? PasskeyAssertionForm.ERROR : "1", safeTarget);
        }
        sessions.recordStepUp(session.sessionId(), clientAddress);
        Instant now = clock.instant();
        String refreshed = codec.encodeSession(session.withTotpVerified(now, session.totpEnrolled()));
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        int maxAge = (int) Math.max(60L, config.session().absoluteTimeout().toSeconds());
        return Response.seeOther(URI.create(safeTarget))
                .cookie(codec.sessionCookie(refreshed, secure, maxAge))
                .build();
    }

    private static Response stepUpRefused(String error, String safeTarget) {
        return Response.seeOther(URI.create(STEP_UP_PATH + "?error=" + error + "&returnTo="
                + URLEncoder.encode(safeTarget, StandardCharsets.UTF_8))).build();
    }

    private Response passkeyStepUpPage(WebSessionInfo session, String safeTarget) {
        String options;
        try {
            options = passkeys.assertionOptions(session.userId());
        } catch (DomainException refused) {
            return stepUpRefused(PasskeyAssertionForm.ERROR, safeTarget);
        }
        TemplateInstance page = stepUpPasskeyTemplate
                .data("active", "security")
                .data("flash", null)
                .data("options", options)
                .data("passkeyOrigin", passkeyOrigin.configured().orElseThrow())
                .data("returnTo", safeTarget)
                .data("codeUrl", stepUpUrl(safeTarget));
        return Response.ok(UiTemplateSupport.withCsrf(page, routingContext, csrf)).build();
    }

    @POST
    @Path("/sign-out-everywhere")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response signOutEverywhere(@FormParam("csrf-token") String csrfToken) {
        csrf.require(routingContext, csrfToken);
        WebSessionInfo session = stepUp.currentSession();
        if (session == null) {
            return redirectToLogin();
        }
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        users.signOutEverywhere(session.userId(), session.username(), clientAddress);
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        return Response.seeOther(URI.create(LOGIN_PAGE))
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

    static Response redirectToLogin() {
        return Response.seeOther(URI.create(LOGIN_PAGE)).build();
    }

    private int maxAgeSeconds() {
        return (int) ENROLMENT_TTL.toSeconds();
    }

    /** {@code stale} marks a passkey of another host name, which no longer works. */
    public record PasskeyRow(UUID id, String label, String host, String transports, Instant createdAt,
            Instant lastUsedAt, boolean stale) {
    }

    @RegisterForReflection
    public record SessionRow(UUID id, boolean current, Instant createdAt, Instant lastSeenAt, String signInAddress,
            String lastSeenAddress, String userAgent) {
    }

    static Response redirectToStepUp(String returnTo) {
        return Response.seeOther(URI.create(stepUpUrl(returnTo))).build();
    }

    static String stepUpUrl(String returnTo) {
        return STEP_UP_PATH + "?returnTo=" + URLEncoder.encode(safeLocalPath(returnTo), StandardCharsets.UTF_8);
    }

    static String oauthStepUpUrl(String returnTo) {
        return stepUpUrl(returnTo);
    }

    private static String safeLocalPath(String candidate) {
        return UiRedirectTargets.localTarget(candidate);
    }
}
