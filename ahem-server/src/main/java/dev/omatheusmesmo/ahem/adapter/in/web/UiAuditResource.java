package dev.omatheusmesmo.ahem.adapter.in.web;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.security.UserAdminService;
import dev.omatheusmesmo.ahem.domain.AuditEvent;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.INSTANCE_ADMIN)
@Path("/ui/audit")
public class UiAuditResource {

    private static final int DEFAULT_PAGE_SIZE = 50;

    private final Template auditTemplate;
    private final AuditService audit;
    private final UserAdminService users;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    @Inject
    UiAuditResource(
            @Location("ui/audit.html") Template auditTemplate,
            AuditService audit,
            UserAdminService users,
            UiCsrf csrf,
            RoutingContext routingContext) {
        this.auditTemplate = auditTemplate;
        this.audit = audit;
        this.users = users;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page(
            @QueryParam("page") @DefaultValue("0") int page,
            @QueryParam("size") @DefaultValue("50") int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(PageRequest.MAX_SIZE, Math.max(1, size <= 0 ? DEFAULT_PAGE_SIZE : size));
        Map<UUID, String> usernames = new HashMap<>();
        List<AuditEventView> events = audit.list(new PageRequest(safePage, safeSize)).stream()
                .map(event -> toView(event, ownerOf(event, usernames)))
                .toList();
        TemplateInstance rendered = auditTemplate
                .data("active", "audit")
                .data("flash", null)
                .data("events", events)
                .data("page", safePage)
                .data("size", safeSize)
                .data("hasPrevious", safePage > 0)
                .data("previousPage", Math.max(0, safePage - 1))
                .data("hasNext", events.size() == safeSize)
                .data("nextPage", safePage + 1);
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    private String ownerOf(AuditEvent event, Map<UUID, String> usernames) {
        if (!event.actsThroughNamedCredential() || event.actorUserId() == null) {
            return null;
        }
        return usernames.computeIfAbsent(event.actorUserId(), id -> users.usernameOf(id).orElse(null));
    }

    private static AuditEventView toView(AuditEvent event, String owner) {
        return new AuditEventView(
                event.id(),
                event.at(),
                event.actor(),
                owner,
                event.actorType(),
                event.action(),
                event.target() == null ? "-" : event.target(),
                event.outcome(),
                event.clientAddress() == null ? "-" : event.clientAddress());
    }

    @RegisterForReflection
    public record AuditEventView(
            UUID id,
            Instant at,
            String actor,
            String owner,
            String actorType,
            String action,
            String target,
            String outcome,
            String clientAddress) {
    }
}
