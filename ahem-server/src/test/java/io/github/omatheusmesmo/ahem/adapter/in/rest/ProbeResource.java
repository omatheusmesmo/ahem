package io.github.omatheusmesmo.ahem.adapter.in.rest;

import java.util.UUID;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import io.github.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import io.github.omatheusmesmo.ahem.domain.DomainException;
import io.github.omatheusmesmo.ahem.domain.IllegalStatusTransitionException;
import io.github.omatheusmesmo.ahem.domain.PublicationStatus;
import io.github.omatheusmesmo.ahem.domain.Roles;

/**
 * Exists only in the tests: operations that need a given role or fail in a given way, for behaviour
 * that no real resource exposes yet.
 */
@Path("/api/v1/probe")
@Produces(MediaType.TEXT_PLAIN)
public class ProbeResource {

    static final UUID RECORD = UUID.fromString("00000000-0000-0000-0000-00000000cafe");
    static final String INTERNAL_DETAIL = "jdbc:postgresql://db.internal/ahem password=hunter2";

    @GET
    @Path("/approve")
    @RolesAllowed(Roles.APPROVER)
    public String approve() {
        return "approved";
    }

    @GET
    @Path("/edit")
    @RolesAllowed(Roles.EDITOR)
    public String edit() {
        return "edited";
    }

    @GET
    @Path("/domain-rule")
    @RolesAllowed(Roles.READER)
    public String domainRule() {
        throw new DomainException("A publication needs a scheduled time before it can be scheduled");
    }

    @GET
    @Path("/illegal-transition")
    @RolesAllowed(Roles.READER)
    public String illegalTransition() {
        throw new IllegalStatusTransitionException(PublicationStatus.PUBLISHED, PublicationStatus.DRAFT);
    }

    @GET
    @Path("/concurrent-update")
    @RolesAllowed(Roles.READER)
    public String concurrentUpdate() {
        throw new ConcurrentUpdateException("Publication", RECORD);
    }

    @GET
    @Path("/unexpected")
    @RolesAllowed(Roles.READER)
    public String unexpected() {
        throw new IllegalStateException(INTERNAL_DETAIL);
    }
}
