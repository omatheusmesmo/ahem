package dev.omatheusmesmo.ahem.adapter.in.web;

import java.math.BigDecimal;
import java.net.URI;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.annotation.security.RolesAllowed;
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

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.adapter.in.security.WebSessionCodec;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.limits.Limits;
import dev.omatheusmesmo.ahem.application.limits.LimitsService;
import dev.omatheusmesmo.ahem.application.limits.Usage;
import dev.omatheusmesmo.ahem.application.network.x.XNetworkPricingConfig;
import dev.omatheusmesmo.ahem.application.port.PasswordHashBusyException;
import dev.omatheusmesmo.ahem.application.security.AppUserService;
import dev.omatheusmesmo.ahem.application.security.UserAdminService;
import dev.omatheusmesmo.ahem.application.settings.UserSettingsService;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.vertx.ext.web.RoutingContext;

/**
 * What the signed-in user sets for themselves. Each form changes one thing, so saving one never removes another.
 */
@RolesAllowed(Roles.READER)
@Path("/ui/settings")
public class UiSettingsResource {

    private static final String SETTINGS_PAGE = "/ui/settings";
    private static final String LOGIN_PAGE = "/ui/login";
    private static final Pattern BUDGET_FORMAT = Pattern.compile("\\d{1,7}(\\.\\d{1,4})?");
    private static final BigDecimal MAX_BUDGET = new BigDecimal("1000000");
    private static final int MAX_URL_LENGTH = 2048;
    private static final int MIN_SECRET_LENGTH = 16;
    private static final int MAX_SECRET_LENGTH = 512;
    private static final int MAX_PASSWORD_LENGTH = 256;
    private static final long MEBIBYTE = 1024L * 1024;

    private final Template template;
    private final UserSettingsService settings;
    private final XNetworkPricingConfig pricing;
    private final LimitsService limits;
    private final UserAdminService users;
    private final AppUserService accounts;
    private final CurrentActor currentActor;
    private final StepUpGuard stepUp;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;
    private final WebSessionCodec codec;
    private final PasswordHashBusyPage busyPage;

    @Inject
    UiSettingsResource(
            @Location("ui/settings.html") Template template,
            UserSettingsService settings,
            XNetworkPricingConfig pricing,
            LimitsService limits,
            UserAdminService users,
            AppUserService accounts,
            CurrentActor currentActor,
            StepUpGuard stepUp,
            AuditService audit,
            AuditActorResolver actorResolver,
            UiCsrf csrf,
            RoutingContext routingContext,
            WebSessionCodec codec,
            PasswordHashBusyPage busyPage) {
        this.busyPage = busyPage;
        this.template = template;
        this.settings = settings;
        this.pricing = pricing;
        this.limits = limits;
        this.users = users;
        this.accounts = accounts;
        this.currentActor = currentActor;
        this.stepUp = stepUp;
        this.audit = audit;
        this.actorResolver = actorResolver;
        this.csrf = csrf;
        this.routingContext = routingContext;
        this.codec = codec;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(@QueryParam("flash") String flash) {
        return settingsPage(UiNotice.text(flash), null);
    }

    private TemplateInstance settingsPage(String flash, String refusal) {
        UUID userId = currentActor.userId();
        AppUser user = users.get(userId);
        UserSettingsService.Settings current = settings.get(userId);
        Limits allowed = limits.limitsOf(userId);
        Usage used = limits.usageOf(userId);
        TemplateInstance rendered = template
                .data("active", "settings")
                .data("flash", flash)
                .data("refusal", refusal)
                .data("username", user.username())
                .data("displayName", user.account().displayName())
                .data("email", user.account().email())
                .data("role", user.account().roleCeiling().name().toLowerCase(Locale.ROOT))
                .data("media", used.mediaBytes() / MEBIBYTE + " of " + allowed.mediaBytes() / MEBIBYTE + " MiB")
                .data("accounts", used.accounts() + " of " + allowed.accounts())
                .data("publications", used.publicationsToday() + " of " + allowed.publicationsPerDay())
                .data("budget", amount(current.xMonthlyBudgetUsd()))
                .data("defaultBudget", pricing.monthlyBudget().map(UiSettingsResource::amount).orElse(null))
                .data("webhookConfigured", current.webhookConfigured())
                .data("canChange", currentActor.roles().contains(Role.APPROVER))
                .data("stepUpFresh", stepUp.isWebStepUpFresh())
                .data("stepUpUrl", UiSecurityResource.stepUpUrl(SETTINGS_PAGE));
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @RolesAllowed(Roles.APPROVER)
    @POST
    @Path("budget")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response saveBudget(@FormParam("budget") String budget, @FormParam("csrf-token") String token) {
        return change(token, () -> {
            String text = budget == null ? "" : budget.strip();
            BigDecimal value = null;
            if (!text.isEmpty()) {
                if (!BUDGET_FORMAT.matcher(text).matches() || new BigDecimal(text).compareTo(MAX_BUDGET) > 0) {
                    return refused("Give the budget in dollars, from 0 to 1000000.");
                }
                value = new BigDecimal(text);
            }
            settings.changeXMonthlyBudget(currentActor.userId(), value);
            recordChange();
            return UiWebFlash.redirect(SETTINGS_PAGE, UiNotice.X_BUDGET_SAVED);
        });
    }

    @RolesAllowed(Roles.APPROVER)
    @POST
    @Path("webhook")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response saveWebhook(@FormParam("url") String url, @FormParam("secret") String secret,
            @FormParam("csrf-token") String token) {
        return change(token, () -> {
            String signing = secret == null ? "" : secret.strip();
            if (url == null || url.isBlank() || url.length() > MAX_URL_LENGTH || !signing.isEmpty()
                    && (signing.length() < MIN_SECRET_LENGTH || signing.length() > MAX_SECRET_LENGTH)) {
                return refused("Give the webhook address and, to sign deliveries, a secret of 16 to 512 characters.");
            }
            try {
                settings.changeWebhook(currentActor.userId(), url, signing);
            } catch (DomainException refused) {
                return refused(refused.getMessage());
            }
            recordChange();
            return UiWebFlash.redirect(SETTINGS_PAGE, UiNotice.WEBHOOK_SAVED);
        });
    }

    @RolesAllowed(Roles.APPROVER)
    @POST
    @Path("webhook/remove")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response removeWebhook(@FormParam("csrf-token") String token) {
        return change(token, () -> {
            settings.changeWebhook(currentActor.userId(), null, null);
            recordChange();
            return UiWebFlash.redirect(SETTINGS_PAGE, UiNotice.WEBHOOK_REMOVED);
        });
    }

    /** A new password ends every session of the user, this one too, so the browser is sent to sign in again. */
    @POST
    @Path("password")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response changePassword(@FormParam("currentPassword") String current,
            @FormParam("newPassword") String replacement, @FormParam("confirmPassword") String confirmation,
            @FormParam("csrf-token") String token) {
        return change(token, () -> {
            if (!isPassword(current) || !isPassword(replacement) || !replacement.equals(confirmation)) {
                return refused("Fill in the three fields and repeat the new password exactly.");
            }
            AuditActorResolver.ActorInfo actor = actorResolver.current();
            char[] old = current.toCharArray();
            char[] chosen = replacement.toCharArray();
            try {
                accounts.changePassword(currentActor.userId(), old, chosen, actor.actor(), actor.actorType(),
                        actor.clientAddress());
            } catch (DomainException refused) {
                return refused(refused.getMessage());
            } catch (PasswordHashBusyException busy) {
                return busyPage.response(actor.clientAddress());
            } finally {
                Arrays.fill(old, '\0');
                Arrays.fill(chosen, '\0');
            }
            boolean secure = WebSessionCodec.isSecureRequest(routingContext);
            return Response.seeOther(URI.create(LOGIN_PAGE))
                    .cookie(codec.clearSessionCookie(secure), codec.clearChallengeCookie(secure))
                    .build();
        });
    }

    private Response change(String token, Change change) {
        csrf.require(routingContext, token);
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp(SETTINGS_PAGE);
        }
        return change.apply();
    }

    private Response refused(String message) {
        return Response.status(422).type(MediaType.TEXT_HTML).entity(settingsPage(null, message)).build();
    }

    private void recordChange() {
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "USER_SETTINGS_CHANGED", currentActor.userId().toString(),
                "SUCCESS", actor.clientAddress());
    }

    private static boolean isPassword(String value) {
        return value != null && !value.isBlank() && value.length() <= MAX_PASSWORD_LENGTH;
    }

    private static String amount(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    private interface Change {
        Response apply();
    }
}
