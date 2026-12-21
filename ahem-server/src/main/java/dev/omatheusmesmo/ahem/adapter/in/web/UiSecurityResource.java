package dev.omatheusmesmo.ahem.adapter.in.web;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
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
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionInfo;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.AppUserService.TotpEnrolment;
import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

@RequestScoped
@Path("/ui/security")
public class UiSecurityResource {

    private final Template securityTemplate;
    private final Template totpEnrollTemplate;
    private final Template totpRecoveryTemplate;
    private final Template stepUpTemplate;
    private final AppUserService users;
    private final WebSessionCodec codec;
    private final WebSecurityConfig config;
    private final StepUpGuard stepUp;
    private final UiCsrf csrf;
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
    public TemplateInstance enrollPage(@QueryParam("error") String error) {
        WebSessionInfo session = stepUp.currentSession();
        TotpEnrolment enrolment = users.beginTotpEnrolment(session.userId());
        TemplateInstance rendered = totpEnrollTemplate
                .data("active", "security")
                .data("flash", null)
                .data("showError", error != null)
                .data("base32Secret", enrolment.base32Secret())
                .data("qrSvg", enrolment.qrSvg())
                .data("required", config.totp().required());
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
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
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        Optional<List<String>> recoveryCodes = users.confirmTotpEnrolment(session.userId(), code, clientAddress);
        if (recoveryCodes.isEmpty()) {
            return Response.seeOther(URI.create("/ui/security/totp?error=1")).build();
        }
        Instant now = clock.instant();
        String refreshed = codec.encodeSession(session.withTotpVerified(now, true));
        boolean secure = WebSessionCodec.isSecureRequest(routingContext);
        int maxAge = (int) Math.max(60L, config.session().absoluteTimeout().toSeconds());
        TemplateInstance rendered = totpRecoveryTemplate
                .data("active", "security")
                .data("flash", "Two-factor authentication is now enabled.")
                .data("recoveryCodes", recoveryCodes.get());
        return Response.ok(UiTemplateSupport.withCsrf(rendered, routingContext, csrf))
                .cookie(codec.sessionCookie(refreshed, secure, maxAge))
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
                .data("returnTo", safeReturnTo(returnTo));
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
        String safeTarget = safeReturnTo(returnTo);
        String clientAddress = ClientAddressResolver.resolve(routingContext.request());
        boolean verified = users.verifyStepUpCode(session.userId(), code, session.username(), "web", clientAddress);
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

    static Response redirectToStepUp(String returnTo) {
        return Response.seeOther(URI.create("/ui/security/step-up?returnTo="
                + URLEncoder.encode(safeReturnTo(returnTo), StandardCharsets.UTF_8))).build();
    }

    private static String safeReturnTo(String candidate) {
        if (candidate == null || candidate.isBlank() || !candidate.startsWith("/") || candidate.startsWith("//")) {
            return "/ui/dashboard";
        }
        return candidate;
    }
}
