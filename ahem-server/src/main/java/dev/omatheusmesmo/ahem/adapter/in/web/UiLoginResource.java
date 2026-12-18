package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;

@Path("/ui/login")
public class UiLoginResource {

    private final Template login;

    @Inject
    UiLoginResource(@Location("ui/login.html") Template login) {
        this.login = login;
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    public TemplateInstance loginPage(@QueryParam("error") String error, @QueryParam("expired") String expired) {
        boolean showError = error != null;
        boolean showExpired = expired != null;
        return login.data("showError", showError, "showExpired", showExpired);
    }
}
