package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.annotation.security.PermitAll;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import io.quarkus.arc.properties.IfBuildProperty;
import io.quarkus.security.identity.SecurityIdentity;

/** Test-only route on a public path that says who the request is, compiled in by one test profile only. */
@Path("/_static/ahem-test-identity")
@IfBuildProperty(name = "it.identity-probe.enabled", stringValue = "true")
public class ExtensionCookieProbeResource {

    private final SecurityIdentity identity;

    ExtensionCookieProbeResource(SecurityIdentity identity) {
        this.identity = identity;
    }

    @GET
    @PermitAll
    @Produces(MediaType.TEXT_PLAIN)
    public String whoAmI() {
        return identity.isAnonymous() ? "anonymous" : "identity:" + identity.getPrincipal().getName();
    }
}
