package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.server.ServerResponseFilter;

import io.quarkus.qute.Location;
import io.quarkus.qute.Template;

/**
 * Gives a person whose role does not allow a web UI page a page instead of a problem document.
 */
@ApplicationScoped
public class UiForbiddenPage {

    private static final int FORBIDDEN = 403;
    private static final String MESSAGE = "Your role does not allow this. Ask the instance administrator if you need it.";

    private final Template refused;

    public UiForbiddenPage(@Location("ui/refused.html") Template refused) {
        this.refused = refused;
    }

    @ServerResponseFilter
    public void render(ContainerRequestContext request, ContainerResponseContext response) {
        String path = request.getUriInfo().getPath();
        if (response.getStatus() != FORBIDDEN || !(path.startsWith("/ui/") || path.startsWith("ui/"))
                || MediaType.TEXT_HTML_TYPE.isCompatible(response.getMediaType())) {
            return;
        }
        response.setEntity(refused.data("message", MESSAGE).render(), null, MediaType.TEXT_HTML_TYPE);
    }
}
