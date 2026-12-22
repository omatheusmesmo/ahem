package dev.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import dev.omatheusmesmo.ahem.api.StorageResponse;
import dev.omatheusmesmo.ahem.application.media.StorageService;
import dev.omatheusmesmo.ahem.application.media.StorageStatus;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/admin/storage")
@Produces(MediaType.APPLICATION_JSON)
public class StorageResource {

    private final StorageService storage;

    public StorageResource(StorageService storage) {
        this.storage = storage;
    }

    @GET
    @RolesAllowed(Roles.INSTANCE_ADMIN)
    public StorageResponse status() {
        StorageStatus status = storage.status();
        return new StorageResponse(status.totalBytes(), status.freeBytes(), status.mediaBytes(),
                status.reserveBytes());
    }
}
