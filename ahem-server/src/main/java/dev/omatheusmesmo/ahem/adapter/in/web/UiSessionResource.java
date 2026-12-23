package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.adapter.in.problem.ErrorPageText;
import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemType;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;

@Path("/ui")
public class UiSessionResource {

    private final Template sessionExpired;

    @Inject
    UiSessionResource(
            @Location("ui/session-expired.html") Template sessionExpired) {
        this.sessionExpired = sessionExpired;
    }

    @GET
    @Path("session-expired")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance sessionExpiredPage() {
        return sessionExpired.instance();
    }

    /**
     * The page of one of the fixed error codes. Nothing else in the address is read.
     */
    @GET
    @Path("error")
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance errorPage(@QueryParam("code") String code) {
        ErrorPageText text = ErrorPageText.byCode(code).orElse(ErrorPageText.INVALID_INPUT);
        throw problemType(text).problem().build();
    }

    private static ProblemType problemType(ErrorPageText text) {
        return switch (text) {
            case CSRF -> ProblemType.CSRF_TOKEN_INVALID;
            case NOT_FOUND -> ProblemType.RESOURCE_NOT_FOUND;
            case CONFLICT -> ProblemType.CONCURRENT_UPDATE;
            case STEP_UP_REQUIRED -> ProblemType.STEP_UP_REQUIRED;
            default -> ProblemType.INVALID_REQUEST;
        };
    }
}
