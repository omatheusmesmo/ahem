package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Arrays;
import java.util.List;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.application.limits.LimitsConfig;
import dev.omatheusmesmo.ahem.application.network.x.XNetworkPricingConfig;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.security.InvitationConfig;
import dev.omatheusmesmo.ahem.application.security.WebSecurityConfig;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.vertx.ext.web.RoutingContext;

/**
 * The settings of the instance as the server runs with them. They come from the environment, so the page only shows
 * them, and it shows no credential.
 */
@RolesAllowed(Roles.INSTANCE_ADMIN)
@Path("/ui/admin/instance")
public class UiAdminInstanceResource {

    private static final long MEBIBYTE = 1024L * 1024;

    private final Template template;
    private final OAuthConfig oauth;
    private final LimitsConfig limits;
    private final WebSecurityConfig security;
    private final InvitationConfig invitations;
    private final XNetworkPricingConfig pricing;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    @Inject
    UiAdminInstanceResource(
            @Location("ui/admin-instance.html") Template template,
            OAuthConfig oauth,
            LimitsConfig limits,
            WebSecurityConfig security,
            InvitationConfig invitations,
            XNetworkPricingConfig pricing,
            UiCsrf csrf,
            RoutingContext routingContext) {
        this.template = template;
        this.oauth = oauth;
        this.limits = limits;
        this.security = security;
        this.invitations = invitations;
        this.pricing = pricing;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page() {
        List<NetworkRow> networks = Arrays.stream(Network.values())
                .map(network -> new NetworkRow(NetworkClientSettings.slug(network),
                        NetworkClientSettings.isEnabled(oauth, network),
                        NetworkClientSettings.isConfigured(oauth, network),
                        NetworkClientSettings.isSharedAppEnabled(oauth, network)))
                .toList();
        TemplateInstance rendered = template
                .data("active", "instance")
                .data("flash", null)
                .data("publicBaseUrl", oauth.publicBaseUrl())
                .data("networks", networks)
                .data("media", limits.mediaBytes().asLongValue() / MEBIBYTE + " MiB, at most "
                        + limits.maxMediaBytes().asLongValue() / MEBIBYTE + " MiB")
                .data("accounts", limits.accounts() + ", at most " + limits.maxAccounts())
                .data("publications", limits.publicationsPerDay() + ", at most " + limits.maxPublicationsPerDay())
                .data("totpRequired", security.totp().required())
                .data("stepUpMinutes", security.stepUp().maxAge().toMinutes())
                .data("invitationHours", invitations.ttl().toHours())
                .data("xBudget", pricing.monthlyBudget().map(budget -> budget.toPlainString() + " USD").orElse("none"));
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @RegisterForReflection
    public record NetworkRow(String name, boolean enabled, boolean instanceApp, boolean shared) {
    }
}
