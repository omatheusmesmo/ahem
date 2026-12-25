package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Optional;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import dev.omatheusmesmo.ahem.adapter.in.security.ClientAddressResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitBuckets;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitResponseWriter;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitService;
import dev.omatheusmesmo.ahem.application.security.oauth.DeviceAuthorizationService;
import dev.omatheusmesmo.ahem.application.security.oauth.DeviceAuthorizationService.PendingDevice;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthProtocolException;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthScopeRole;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

/**
 * The verification page of the device authorization grant. A code is never taken from a link: the person types it,
 * and every attempt counts against a rate limit so that codes cannot be searched.
 */
@RolesAllowed(Roles.READER)
@Path("/ui/device")
public class UiDeviceResource {

    private static final String DECISION_APPROVE = "approve";
    private static final String UNKNOWN_CODE = "That code is not waiting for a sign-in. Check it, or start again in the "
            + "program if more than a few minutes have passed.";
    private static final String APPROVED = "Signed in. Go back to the program: it continues by itself within a few "
            + "seconds.";
    private static final String DENIED = "Denied. The program gets no access.";
    private static final String TOO_MANY_ATTEMPTS = "Too many code attempts. Wait before trying again.";

    private final Template entryTemplate;
    private final Template confirmTemplate;
    private final DeviceAuthorizationService devices;
    private final RoleConsent consent;
    private final CurrentActor currentActor;
    private final UiCsrf csrf;
    private final RateLimitService limits;
    private final RateLimitResponseWriter writer;
    private final RoutingContext routingContext;

    @Inject
    UiDeviceResource(
            @Location("ui/device.html") Template entryTemplate,
            @Location("ui/device-confirm.html") Template confirmTemplate,
            DeviceAuthorizationService devices,
            RoleConsent consent,
            CurrentActor currentActor,
            UiCsrf csrf,
            RateLimitService limits,
            RateLimitResponseWriter writer,
            RoutingContext routingContext) {
        this.entryTemplate = entryTemplate;
        this.confirmTemplate = confirmTemplate;
        this.devices = devices;
        this.consent = consent;
        this.currentActor = currentActor;
        this.csrf = csrf;
        this.limits = limits;
        this.writer = writer;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public Response entryPage() {
        return entry(Response.Status.OK, null, null);
    }

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response lookUp(@FormParam("csrf-token") String csrfToken, @FormParam("code") String code) {
        csrf.require(routingContext, csrfToken);
        Optional<Response> refused = refuseTooManyAttempts();
        if (refused.isPresent()) {
            return refused.get();
        }
        return devices.findPending(code)
                .map(pending -> confirm(pending, null, consent.noticeFor(pending.scope())))
                .orElseGet(this::unknownCode);
    }

    @POST
    @Path("/decision")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response decide(
            @FormParam("csrf-token") String csrfToken,
            @FormParam("code") String code,
            @FormParam("decision") String decision,
            @FormParam("role") String rawRole) {
        csrf.require(routingContext, csrfToken);
        Optional<Response> refused = refuseTooManyAttempts();
        if (refused.isPresent()) {
            return refused.get();
        }
        Optional<PendingDevice> pending = devices.findPending(code);
        if (pending.isEmpty()) {
            return unknownCode();
        }
        return DECISION_APPROVE.equals(decision) ? approve(pending.get(), rawRole) : deny(pending.get());
    }

    private Response approve(PendingDevice pending, String rawRole) {
        RoleConsent.Choice choice = consent.choose(rawRole);
        if (choice.refusal() != null) {
            return entry(Response.Status.BAD_REQUEST, choice.refusal(), null);
        }
        if (choice.needsStepUp()) {
            return confirm(pending, UiSecurityResource.stepUpUrl(DeviceAuthorizationService.VERIFICATION_PATH), null);
        }
        try {
            if (!devices.approve(pending.id(), currentActor.userId(), choice.role())) {
                return unknownCode();
            }
        } catch (OAuthProtocolException invalid) {
            return entry(Response.Status.BAD_REQUEST, invalid.description(), null);
        }
        consent.record("OAUTH_DEVICE_APPROVED", pending.clientId());
        consent.recordApproverGrant(choice.role(), pending.clientId());
        return entry(Response.Status.OK, null, APPROVED);
    }

    private Response deny(PendingDevice pending) {
        if (!devices.deny(pending.id(), currentActor.userId())) {
            return unknownCode();
        }
        consent.record("OAUTH_DEVICE_DENIED", pending.clientId());
        return entry(Response.Status.OK, null, DENIED);
    }

    private Optional<Response> refuseTooManyAttempts() {
        String bucket = RateLimitBuckets.DEVICE_CODE;
        long wait = limits.consume(bucket, currentActor.userId().toString());
        if (wait == 0) {
            bucket = RateLimitBuckets.DEVICE_CODE_INSTANCE;
            wait = limits.consume(bucket, RateLimitBuckets.INSTANCE_KEY);
        }
        if (wait == 0) {
            return Optional.empty();
        }
        limits.auditRefusal(bucket, "web", ClientAddressResolver.resolve(routingContext.request()));
        return Optional.of(Response.status(429)
                .header("Retry-After", wait)
                .type(MediaType.TEXT_HTML)
                .entity(writer.uiMessagePage(TOO_MANY_ATTEMPTS, wait))
                .build());
    }

    private Response unknownCode() {
        return entry(Response.Status.BAD_REQUEST, UNKNOWN_CODE, null);
    }

    private Response entry(Response.Status status, String error, String done) {
        TemplateInstance page = entryTemplate
                .data("error", error)
                .data("done", done)
                .data("csrfToken", csrf.token(routingContext));
        return html(status, page);
    }

    private Response confirm(PendingDevice pending, String stepUpUrl, String notice) {
        TemplateInstance page = confirmTemplate
                .data("clientName", pending.clientName())
                .data("userCode", pending.userCode())
                .data("roles", consent.options(OAuthScopeRole.defaultRequestedRole(pending.scope())))
                .data("notice", notice)
                .data("stepUpUrl", stepUpUrl)
                .data("csrfToken", csrf.token(routingContext));
        return html(Response.Status.OK, page);
    }

    private static Response html(Response.Status status, TemplateInstance page) {
        return Response.status(status).type(MediaType.TEXT_HTML).entity(page.render()).build();
    }
}
