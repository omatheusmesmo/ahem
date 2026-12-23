package dev.omatheusmesmo.ahem.adapter.in.security;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import org.eclipse.microprofile.config.Config;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemDocument;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;

/**
 * Refuses cross-site state-changing requests under {@code /ui/} with a standalone card. The check runs before
 * routing, so it also covers the sign-in form, whose handler is reached without a session.
 */
@ApplicationScoped
public class UiOriginGuard {

    static final String PUBLIC_BASE_URL = "ahem.public-base-url";
    static final String REFUSED_MESSAGE = "This form was sent from another site, so it was refused. Open the sign-in"
            + " page in this browser tab, enter your details there and submit it again.";

    private final Config config;
    private final Template refused;

    public UiOriginGuard(Config config, @Location("ui/refused.html") Template refused) {
        this.config = config;
        this.refused = refused;
    }

    @ServerRequestFilter(preMatching = true)
    public Response refuseCrossSiteRequests(ContainerRequestContext requestContext) {
        UriInfo uri = requestContext.getUriInfo();
        String path = normalize(uri.getPath());
        String origin = requestContext.getHeaderString("Origin");
        String secFetchSite = requestContext.getHeaderString("Sec-Fetch-Site");
        if (UiOriginPolicy.allowed(requestContext.getMethod(), path, secFetchSite, origin, ownOrigins(uri.getBaseUri()))) {
            return null;
        }
        return Response.status(Response.Status.FORBIDDEN)
                .type(MediaType.TEXT_HTML_TYPE)
                .entity(refused.data("message", REFUSED_MESSAGE)
                        .data("errorId", ProblemDocument.logged(ProblemDocument.ABOUT_BLANK, "Forbidden", 403,
                                "Cross-site request refused", path, null).errorId())
                        .render())
                .build();
    }

    /**
     * The request's own host and port are accepted over either scheme. A TLS proxy that does not forward the scheme
     * makes the browser send an https Origin for a request that arrives as http, and a cross-site page cannot send
     * this host as its Origin.
     */
    private List<UiOriginPolicy.Origin> ownOrigins(URI baseUri) {
        List<UiOriginPolicy.Origin> origins = new ArrayList<>();
        if (baseUri != null && baseUri.getHost() != null) {
            origins.add(UiOriginPolicy.of("http", baseUri.getHost(), baseUri.getPort()));
            origins.add(UiOriginPolicy.of("https", baseUri.getHost(), baseUri.getPort()));
        }
        Optional<String> configured = config.getOptionalValue(PUBLIC_BASE_URL, String.class);
        configured.flatMap(UiOriginPolicy::parse).ifPresent(origins::add);
        return origins;
    }

    private static String normalize(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return "/";
        }
        return rawPath.startsWith("/") ? rawPath : "/" + rawPath;
    }
}
