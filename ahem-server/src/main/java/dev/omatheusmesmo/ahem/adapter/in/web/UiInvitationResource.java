package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Map;
import dev.omatheusmesmo.ahem.domain.RejectedFieldException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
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

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemDocument;
import dev.omatheusmesmo.ahem.adapter.in.security.ClientAddressResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitBuckets;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitResponseWriter;
import dev.omatheusmesmo.ahem.adapter.in.security.RateLimitService;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec.PendingAccount;
import dev.omatheusmesmo.ahem.application.port.PasswordHashBusyException;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.AppUserService.TotpEnrolment;
import dev.omatheusmesmo.ahem.application.security.InvitationService;
import dev.omatheusmesmo.ahem.application.security.InvitationService.ChosenAccount;
import dev.omatheusmesmo.ahem.application.security.InvitationUnusableException;
import dev.omatheusmesmo.ahem.domain.DomainException;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.core.http.Cookie;
import io.vertx.ext.web.RoutingContext;

/**
 * The anonymous pages that accept an invitation: choose a user name and password, then enrol the second factor.
 * The account is created only when a code from the new authenticator is confirmed. The token in the hidden field
 * of each form is also what protects the form against cross-site submission, together with the origin check.
 */
@RequestScoped
@Path("/ui/invitation")
public class UiInvitationResource {

    private static final Duration PENDING_TTL = Duration.ofMinutes(10);
    private static final long BUSY_RETRY_AFTER_SECONDS = 5L;

    private final Template accept;
    private final Template enrol;
    private final Template done;
    private final Template unusable;
    private final InvitationService invitations;
    private final AppUserService users;
    private final WebSessionCodec codec;
    private final Clock clock;
    private final RoutingContext routingContext;
    private final RateLimitService limits;
    private final RateLimitResponseWriter writer;

    @Inject
    UiInvitationResource(
            @Location("ui/invitation.html") Template accept,
            @Location("ui/invitation-totp.html") Template enrol,
            @Location("ui/invitation-done.html") Template done,
            @Location("ui/invitation-unusable.html") Template unusable,
            InvitationService invitations,
            AppUserService users,
            WebSessionCodec codec,
            Clock clock,
            RoutingContext routingContext,
            RateLimitService limits,
            RateLimitResponseWriter writer) {
        this.accept = accept;
        this.enrol = enrol;
        this.done = done;
        this.unusable = unusable;
        this.invitations = invitations;
        this.users = users;
        this.codec = codec;
        this.clock = clock;
        this.routingContext = routingContext;
        this.limits = limits;
        this.writer = writer;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public Response page(@QueryParam("token") String token) {
        if (invitations.findUsable(token).isEmpty()) {
            return unusablePage();
        }
        return Response.ok(form(token, "", "", UiForm.NONE)).build();
    }

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public Response choose(
            @FormParam("token") String token,
            @FormParam("username") String username,
            @FormParam("displayName") String displayName,
            @FormParam("password") String password,
            @FormParam("passwordConfirm") String passwordConfirm) {
        if (invitations.findUsable(token).isEmpty()) {
            return unusablePage();
        }
        if (password == null || !password.equals(passwordConfirm)) {
            return rejected(token, username, displayName, "passwordConfirm", "The two passwords do not match.");
        }
        char[] secret = password.toCharArray();
        ChosenAccount chosen;
        try {
            chosen = invitations.choose(username, displayName, secret);
        } catch (DomainException refused) {
            return rejected(token, username, displayName, fieldOf(refused), refused.getMessage());
        } catch (PasswordHashBusyException busy) {
            return busyResponse();
        } finally {
            Arrays.fill(secret, '\0');
        }
        byte[] totpSecret = users.newTotpSecret();
        PendingAccount pending = new PendingAccount(hash(token), clock.instant().plus(PENDING_TTL),
                chosen.username(), chosen.displayName(), chosen.passwordHash(), totpSecret);
        return Response.ok(enrolment(token, pending, false))
                .cookie(codec.pendingAccountCookie(codec.encodePendingAccount(pending), secure(),
                        (int) PENDING_TTL.toSeconds()))
                .build();
    }

    @POST
    @Path("/confirm")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public Response confirm(@FormParam("token") String token, @FormParam("code") String code) {
        if (invitations.findUsable(token).isEmpty()) {
            return unusablePage();
        }
        Optional<PendingAccount> pending = currentPending(token);
        if (pending.isEmpty()) {
            return Response.seeOther(URI.create(InvitationService.ACCEPT_PATH + "?token="
                    + URLEncoder.encode(token, StandardCharsets.UTF_8))).build();
        }
        PendingAccount account = pending.get();
        ChosenAccount chosen = new ChosenAccount(account.username(), account.displayName(), account.passwordHash());
        Optional<List<String>> recoveryCodes;
        try {
            recoveryCodes = invitations.accept(token, chosen, account.totpSecret(), code,
                    ClientAddressResolver.resolve(routingContext.request()));
        } catch (InvitationUnusableException gone) {
            return unusablePage();
        } catch (DomainException refused) {
            return rejected(token, account.username(), account.displayName(), fieldOf(refused),
                    refused.getMessage());
        } catch (PasswordHashBusyException busy) {
            return busyResponse();
        }
        if (recoveryCodes.isEmpty()) {
            return Response.ok(enrolment(token, account, true)).build();
        }
        return Response.ok(done.data("recoveryCodes", recoveryCodes.get()).data("username", account.username()))
                .cookie(codec.pendingAccountCookie("", secure(), 0))
                .build();
    }

    private TemplateInstance form(String token, String username, String displayName, UiForm form) {
        return accept.data("token", token)
                .data("username", username == null ? "" : username)
                .data("displayName", displayName == null ? "" : displayName)
                .data("form", form);
    }

    private Response rejected(String token, String username, String displayName, String field, String message) {
        UiForm refused = UiForm.of("", Map.of(), field, message);
        return Response.status(422).entity(form(token, username, displayName, refused)).build();
    }

    private static String fieldOf(DomainException refused) {
        return refused instanceof RejectedFieldException rejected ? rejected.field() : null;
    }

    private TemplateInstance enrolment(String token, PendingAccount pending, boolean showError) {
        TotpEnrolment enrolment = users.describeTotpEnrolment(pending.username(), pending.totpSecret());
        return enrol.data("token", token)
                .data("base32Secret", enrolment.base32Secret())
                .data("qrSvg", enrolment.qrSvg())
                .data("showError", showError);
    }

    private Response unusablePage() {
        String errorId = ProblemDocument.logged(ProblemDocument.ABOUT_BLANK, "Not Found", 404,
                "Unusable invitation", InvitationService.ACCEPT_PATH, null).errorId();
        return Response.status(Response.Status.NOT_FOUND).type(MediaType.TEXT_HTML)
                .entity(unusable.data("errorId", errorId))
                .build();
    }

    private Response busyResponse() {
        limits.auditRefusal(RateLimitBuckets.PASSWORD_HASH, "web",
                ClientAddressResolver.resolve(routingContext.request()));
        return Response.status(Response.Status.TOO_MANY_REQUESTS)
                .header("Retry-After", BUSY_RETRY_AFTER_SECONDS)
                .type(MediaType.TEXT_HTML)
                .entity(writer.uiPage(RateLimitBuckets.PASSWORD_HASH, BUSY_RETRY_AFTER_SECONDS))
                .build();
    }

    private Optional<PendingAccount> currentPending(String token) {
        Cookie cookie = routingContext.request().getCookie(WebSessionCodec.INVITATION_COOKIE);
        if (cookie == null || cookie.getValue() == null || cookie.getValue().isBlank()) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        String tokenHash = hash(token);
        return codec.decodePendingAccount(cookie.getValue())
                .filter(pending -> pending.tokenHash().equals(tokenHash))
                .filter(pending -> pending.expiresAt().isAfter(now));
    }

    private boolean secure() {
        return WebSessionCodec.isSecureRequest(routingContext);
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
    }
}
