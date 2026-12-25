package dev.omatheusmesmo.ahem.adapter.in.web;

import java.io.IOException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Objects;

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
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.kits.KitCompositionRefusedException;
import dev.omatheusmesmo.ahem.application.media.InsufficientStorageException;
import dev.omatheusmesmo.ahem.application.web.KitImportUiService;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import io.quarkus.security.ForbiddenException;
import io.vertx.ext.web.RoutingContext;

@RolesAllowed(Roles.EDITOR)
@Path("/ui/import")
public class UiKitImportResource {

    private static final int UNPROCESSABLE = 422;
    private static final int INSUFFICIENT_STORAGE = 507;

    private final Template kitImport;
    private final Template kitResult;
    private final KitImportUiService views;
    private final StepUpGuard stepUp;
    private final UiCsrf csrf;
    private final RoutingContext routingContext;

    private final AuditService audit;
    private final AuditActorResolver actorResolver;
    private final CurrentActor currentActor;

    @Inject
    UiKitImportResource(
            @Location("ui/import.html") Template kitImport,
            @Location("ui/import-result.html") Template kitResult,
            KitImportUiService views,
            StepUpGuard stepUp,
            UiCsrf csrf,
            RoutingContext routingContext,
            AuditService audit,
            AuditActorResolver actorResolver,
            CurrentActor currentActor) {
        this.audit = audit;
        this.actorResolver = actorResolver;
        this.currentActor = currentActor;
        this.kitImport = kitImport;
        this.kitResult = kitResult;
        this.views = views;
        this.stepUp = stepUp;
        this.csrf = csrf;
        this.routingContext = routingContext;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance form(@QueryParam("flash") String flash, @QueryParam("n") int created,
            @QueryParam("m") int updated) throws IOException {
        requireKitDirectoryAccess();
        return importPage(UiNotice.text(flash, created, updated), UiForm.NONE);
    }

    private TemplateInstance importPage(String flash, UiForm form) throws IOException {
        TemplateInstance rendered = kitImport
                .data("active", "import")
                .data("flash", flash)
                .data("form", form)
                .data("folders", views.listKitFolders())
                .data("defaultStartDate", LocalDate.now().toString());
        return UiTemplateSupport.withCsrf(rendered, routingContext, csrf);
    }

    @POST
    @Path("preview")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.TEXT_HTML)
    public Response preview(
            @FormParam("path") String path,
            @FormParam("startDate") String startDate,
            @FormParam("importAi") String importAi,
            @FormParam("csrf-token") String token) throws IOException {
        requireKitDirectoryAccess();
        csrf.require(routingContext, token);
        boolean ai = aiFlagged(importAi);
        KitImportResponse response;
        try {
            response = views.dryRun(currentActor.userId(), path, Objects.toString(startDate, ""), ai);
        } catch (DateTimeException unreadable) {
            return refusedImport(path, startDate, importAi, "startDate", "Enter the series start date.");
        } catch (DomainException | ResourceNotFoundException refused) {
            return refusedImport(path, startDate, importAi, "path", refused.getMessage());
        } catch (InsufficientStorageException full) {
            return refusedImport(INSUFFICIENT_STORAGE, path, startDate, importAi, "path", full.getMessage());
        }
        TemplateInstance rendered = kitResult
                .data("active", "import")
                .data("dryRun", true)
                .data("path", path)
                .data("startDate", startDate)
                .data("importAi", ai)
                .data("response", response)
                .data("stepUpFresh", stepUp.isWebStepUpFresh());
        return Response.ok(UiTemplateSupport.withCsrf(rendered, routingContext, csrf)).build();
    }

    @POST
    @Path("run")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Response run(
            @FormParam("path") String path,
            @FormParam("startDate") String startDate,
            @FormParam("importAi") String importAi,
            @FormParam("csrf-token") String token) throws IOException {
        requireKitDirectoryAccess();
        csrf.require(routingContext, token);
        if (!stepUp.isWebStepUpFresh()) {
            return UiSecurityResource.redirectToStepUp("/ui/import");
        }
        boolean ai = aiFlagged(importAi);
        KitImportResponse response;
        try {
            response = views.run(currentActor.userId(), path, Objects.toString(startDate, ""), ai);
        } catch (DateTimeException unreadable) {
            return refusedImport(path, startDate, importAi, "startDate", "Enter the series start date.");
        } catch (KitCompositionRefusedException refused) {
            return refusedImport(path, startDate, importAi, "path",
                    refused.getMessage() + " Preview the folder to see the findings.");
        } catch (DomainException | ResourceNotFoundException refused) {
            return refusedImport(path, startDate, importAi, "path", refused.getMessage());
        } catch (InsufficientStorageException full) {
            return refusedImport(INSUFFICIENT_STORAGE, path, startDate, importAi, "path", full.getMessage());
        }
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "KIT_IMPORTED", path, "SUCCESS", actor.clientAddress());
        return UiWebFlash.redirect("/ui/import", UiNotice.IMPORT_FINISHED, response.created().size(),
                response.updated().size());
    }

    private Response refusedImport(String path, String startDate, String importAi, String field, String message)
            throws IOException {
        return refusedImport(UNPROCESSABLE, path, startDate, importAi, field, message);
    }

    private Response refusedImport(int status, String path, String startDate, String importAi, String field,
            String message) throws IOException {
        UiForm form = UiForm.of("", UiForm.pairs("path", path, "startDate", startDate, "importAi", importAi), field,
                message);
        return Response.status(status).type(MediaType.TEXT_HTML).entity(importPage(null, form)).build();
    }

    private void requireKitDirectoryAccess() {
        if (!currentActor.ownerIsInstanceAdmin()) {
            throw new ForbiddenException("The server kit directory is for the instance administrator");
        }
    }

    private static boolean aiFlagged(String value) {
        return "true".equals(value) || "on".equalsIgnoreCase(value);
    }
}
