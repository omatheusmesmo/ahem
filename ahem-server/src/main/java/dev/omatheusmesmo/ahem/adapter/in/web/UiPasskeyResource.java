package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionInfo;
import dev.omatheusmesmo.ahem.application.security.PasskeyOrigin;
import dev.omatheusmesmo.ahem.application.security.PasskeyService;
import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import dev.omatheusmesmo.ahem.application.security.WebSessionService;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Passkey;
import dev.omatheusmesmo.ahem.domain.PasskeyRegistrationAnswer;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

/**
 * Adds and removes the passkeys of the signed-in user and turns their passkey only setting on and off, never those
 * of another user. The page of the registration ceremony is the only one here served with a script (see the content security
 * policy in the application properties).
 */
@RolesAllowed(Roles.READER)
@Path("/ui/security/passkeys")
public class UiPasskeyResource {

    private static final String SECURITY_PAGE = "/ui/security";
    private static final int SHORT = 1024;
    private static final int LONG = 16 * 1024;

    private final Template registerTemplate;
    private final PasskeyService passkeys;
    private final PasskeyOrigin origin;
    private final StepUpGuard stepUp;
    private final UiCsrf csrf;
    private final WebSessionService sessions;
    private final WebSessionCodec codec;
    private final WebSecurityConfig config;
    private final AuditActorResolver actorResolver;
    private final RoutingContext routingContext;

    UiPasskeyResource(@Location("ui/passkey-register.html") Template registerTemplate, PasskeyService passkeys,
            PasskeyOrigin origin, StepUpGuard stepUp, UiCsrf csrf, WebSessionService sessions, WebSessionCodec codec,
            WebSecurityConfig config, AuditActorResolver actorResolver, RoutingContext routingContext) {
        this.registerTemplate = registerTemplate;
        this.passkeys = passkeys;
        this.origin = origin;
        this.stepUp = stepUp;
        this.csrf = csrf;
        this.sessions = sessions;
        this.codec = codec;
        this.config = config;
        this.actorResolver = actorResolver;
        this.routingContext = routingContext;
    }

    /** Starts a ceremony: a {@code POST}, because it records the challenge. */
    @POST
    @Path("/register")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public Response start(@FormParam("csrf-token") String csrfToken) {
        csrf.require(routingContext, csrfToken);
        WebSessionInfo session = stepUp.currentSession();
        if (session == null) {
            return UiSecurityResource.redirectToLogin();
        }
        if (!session.totpEnrolled()) {
            return UiWebFlash.redirect(SECURITY_PAGE, UiNotice.PASSKEY_NEEDS_TOTP);
        }
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(SECURITY_PAGE);
        }
        String options;
        try {
            options = passkeys.registrationOptions(session.userId());
        } catch (DomainException refused) {
            return UiWebFlash.redirect(SECURITY_PAGE, UiNotice.PASSKEY_NOT_STARTED);
        }
        TemplateInstance page = registerTemplate
                .data("active", "security")
                .data("flash", null)
                .data("options", options)
                .data("passkeyOrigin", origin.configured().orElseThrow())
                .data("maxLabelLength", Passkey.MAX_LABEL_LENGTH);
        return Response.ok(UiTemplateSupport.withCsrf(page, routingContext, csrf)).build();
    }

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response finish(@FormParam("label") String label,
            @FormParam("id") String id,
            @FormParam("rawId") String rawId,
            @FormParam("type") String type,
            @FormParam("clientDataJSON") String clientDataJson,
            @FormParam("attestationObject") String attestationObject,
            @FormParam("transports") String transports,
            @FormParam("csrf-token") String csrfToken) {
        csrf.require(routingContext, csrfToken);
        WebSessionInfo session = stepUp.currentSession();
        if (session == null) {
            return UiSecurityResource.redirectToLogin();
        }
        if (!session.totpEnrolled()) {
            return UiWebFlash.redirect(SECURITY_PAGE, UiNotice.PASSKEY_NEEDS_TOTP);
        }
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(SECURITY_PAGE);
        }
        if (!isWithin(SHORT, id, rawId, type) || !isWithin(LONG, clientDataJson, attestationObject)
                || transports != null && transports.length() > SHORT) {
            return UiWebFlash.redirect(SECURITY_PAGE, UiNotice.PASSKEY_NOT_ADDED);
        }
        PasskeyService.Registered registered;
        try {
            registered = passkeys.register(session.userId(), label, new PasskeyRegistrationAnswer(id, rawId, type,
                    clientDataJson, attestationObject, names(transports)), requester());
        } catch (DomainException refused) {
            return UiWebFlash.redirect(SECURITY_PAGE, UiNotice.PASSKEY_NOT_ADDED);
        }
        return keepingSession(session, registered.sessionVersion(), UiNotice.PASSKEY_ADDED);
    }

    @POST
    @Path("/{id}/remove")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response remove(@PathParam("id") UUID id, @FormParam("csrf-token") String csrfToken) {
        csrf.require(routingContext, csrfToken);
        WebSessionInfo session = stepUp.currentSession();
        if (session == null) {
            return UiSecurityResource.redirectToLogin();
        }
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(SECURITY_PAGE);
        }
        int sessionVersion;
        try {
            sessionVersion = passkeys.remove(session.userId(), id, requester());
        } catch (DomainException refused) {
            return UiWebFlash.redirect(SECURITY_PAGE, UiNotice.PASSKEY_LAST_KEPT);
        }
        return keepingSession(session, sessionVersion, UiNotice.PASSKEY_REMOVED);
    }

    @POST
    @Path("/only/enable")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response enablePasskeyOnly(@FormParam("csrf-token") String csrfToken) {
        csrf.require(routingContext, csrfToken);
        WebSessionInfo session = stepUp.currentSession();
        if (session == null) {
            return UiSecurityResource.redirectToLogin();
        }
        if (!session.totpEnrolled()) {
            return UiWebFlash.redirect(SECURITY_PAGE, UiNotice.PASSKEY_ONLY_REFUSED);
        }
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(SECURITY_PAGE);
        }
        int sessionVersion;
        try {
            sessionVersion = passkeys.enablePasskeyOnly(session.userId(), requester());
        } catch (DomainException refused) {
            return UiWebFlash.redirect(SECURITY_PAGE, UiNotice.PASSKEY_ONLY_REFUSED);
        }
        return keepingSession(session, sessionVersion, UiNotice.PASSKEY_ONLY_ON);
    }

    @POST
    @Path("/only/disable")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response disablePasskeyOnly(@FormParam("csrf-token") String csrfToken) {
        csrf.require(routingContext, csrfToken);
        WebSessionInfo session = stepUp.currentSession();
        if (session == null) {
            return UiSecurityResource.redirectToLogin();
        }
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(SECURITY_PAGE);
        }
        int sessionVersion = passkeys.disablePasskeyOnly(session.userId(), requester());
        return keepingSession(session, sessionVersion, UiNotice.PASSKEY_ONLY_OFF);
    }

    private PasskeyService.Requester requester() {
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        return new PasskeyService.Requester(actor.actor(), actor.actorType(), actor.clientAddress());
    }

    private Response keepingSession(WebSessionInfo session, int sessionVersion, UiNotice notice) {
        sessions.keep(session.sessionId(), sessionVersion);
        String refreshed = codec.encodeSession(session.withSessionVersion(sessionVersion));
        int maxAge = (int) Math.max(60L, config.session().absoluteTimeout().toSeconds());
        return Response.fromResponse(UiWebFlash.redirect(SECURITY_PAGE, notice))
                .cookie(codec.sessionCookie(refreshed, WebSessionCodec.isSecureRequest(routingContext), maxAge))
                .build();
    }

    /** Checked here and not by constraints on the parameters, which would answer before the CSRF check. */
    private static boolean isWithin(int length, String... values) {
        return Arrays.stream(values).allMatch(value -> value != null && !value.isBlank() && value.length() <= length);
    }

    private static List<String> names(String transports) {
        return transports == null ? List.of() : Arrays.asList(transports.split(","));
    }
}
