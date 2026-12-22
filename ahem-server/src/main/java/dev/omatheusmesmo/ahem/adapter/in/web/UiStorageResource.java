package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Locale;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.application.media.StorageService;
import dev.omatheusmesmo.ahem.application.media.StorageStatus;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.INSTANCE_ADMIN)
@Path("/ui/admin/storage")
public class UiStorageResource {

    private static final double BYTES_PER_GIB = 1024.0 * 1024.0 * 1024.0;

    private final Template storageTemplate;
    private final StorageService storage;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    @Inject
    UiStorageResource(@Location("ui/admin-storage.html") Template storageTemplate, StorageService storage,
            UiCsrf csrf, RoutingContext routingContext) {
        this.storageTemplate = storageTemplate;
        this.storage = storage;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance page() {
        StorageStatus status = storage.status();
        TemplateInstance rendered = storageTemplate
                .data("active", "storage")
                .data("flash", null)
                .data("view", new StorageView(gib(status.totalBytes()), gib(status.freeBytes()),
                        gib(status.mediaBytes()), gib(status.reserveBytes())));
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    private static String gib(long bytes) {
        return String.format(Locale.ROOT, "%.1f GiB", bytes / BYTES_PER_GIB);
    }

    @RegisterForReflection
    public record StorageView(String total, String free, String media, String reserve) {
    }
}
