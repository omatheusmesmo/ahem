package dev.omatheusmesmo.ahem.adapter.in.rest;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.ApiKeyCreateRequest;
import dev.omatheusmesmo.ahem.api.ApiKeyCreatedResponse;
import dev.omatheusmesmo.ahem.api.ApiKeyResponse;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.security.ApiKeyService;
import dev.omatheusmesmo.ahem.application.security.CreatedApiKey;
import dev.omatheusmesmo.ahem.domain.ApiKey;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.security.ForbiddenException;

@Path("/api/v1/api-keys")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.READER)
public class ApiKeyResource {

    private final ApiKeyService apiKeys;
    private final StepUpGuard stepUp;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;

    private final CurrentActor currentActor;

    public ApiKeyResource(
            CurrentActor currentActor,
            ApiKeyService apiKeys,
            StepUpGuard stepUp,
            AuditService audit,
            AuditActorResolver actorResolver) {
        this.currentActor = currentActor;
        this.apiKeys = apiKeys;
        this.stepUp = stepUp;
        this.audit = audit;
        this.actorResolver = actorResolver;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public RestResponse<ApiKeyCreatedResponse> create(
            @HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode,
            @Valid @NotNull ApiKeyCreateRequest request) {
        requireKeyManager();
        Set<Role> roles = request.roles().stream().map(Role::fromRoleName).collect(Collectors.toSet());
        requireNoEscalation(roles);
        if (!currentActor.ownerIsInstanceAdmin() || roles.contains(Role.APPROVER) || roles.contains(Role.ADMIN)) {
            stepUp.requireRestStepUp(totpCode);
        }
        CreatedApiKey created = apiKeys.create(currentActor.userId(), request.name().strip(), roles,
                request.expiresAt());
        ApiKey apiKey = created.apiKey();
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "API_KEY_CREATED", apiKey.id().toString(), "SUCCESS",
                actor.clientAddress());
        ApiKeyCreatedResponse body = new ApiKeyCreatedResponse(apiKey.id(), apiKey.name(), apiKey.prefix(),
                roleNames(apiKey), apiKey.createdAt(), apiKey.expiresAt(), created.secret());
        return RestResponse.ResponseBuilder
                .<ApiKeyCreatedResponse> created(URI.create("/api/v1/api-keys/" + apiKey.id()))
                .entity(body).build();
    }

    @GET
    public List<ApiKeyResponse> list(@QueryParam("page") @DefaultValue("0") @Min(0) int page,
            @QueryParam("size") @DefaultValue("20") @Min(1) @Max(PageRequest.MAX_SIZE) int size) {
        requireKeyManager();
        return apiKeys.list(currentActor.userId(), new PageRequest(page, size)).stream()
                .map(ApiKeyResource::toResponse)
                .toList();
    }

    @DELETE
    @Path("/{id}")
    public void revoke(@HeaderParam(StepUpGuard.TOTP_HEADER) String totpCode, @PathParam("id") UUID id) {
        requireKeyManager();
        if (!currentActor.ownerIsInstanceAdmin()) {
            stepUp.requireRestStepUp(totpCode);
        }
        if (!apiKeys.revoke(currentActor.userId(), id)) {
            throw new ResourceNotFoundException("There is no API key " + id);
        }
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "API_KEY_REVOKED", id.toString(), "SUCCESS",
                actor.clientAddress());
    }

    /**
     * Keys of an instance administrator are managed with an {@code admin} key only, as before users existed. A
     * user has no {@code admin} key and manages their own keys with any of their credentials, behind a TOTP code.
     */
    private void requireKeyManager() {
        if (currentActor.ownerIsInstanceAdmin() && !currentActor.isInstanceAdmin()) {
            throw new ForbiddenException();
        }
    }

    private void requireNoEscalation(Set<Role> requested) {
        boolean allowed = requested.stream().allMatch(role -> role == Role.ADMIN
                ? currentActor.isInstanceAdmin()
                : currentActor.roles().contains(role));
        if (!allowed) {
            throw new ForbiddenException("A key cannot carry more than the credential that creates it");
        }
    }

    private static ApiKeyResponse toResponse(ApiKey apiKey) {
        return new ApiKeyResponse(apiKey.id(), apiKey.name(), apiKey.prefix(), roleNames(apiKey), apiKey.createdAt(),
                apiKey.lastUsedAt(), apiKey.expiresAt(), apiKey.revokedAt());
    }

    private static Set<String> roleNames(ApiKey apiKey) {
        return apiKey.roles().stream().sorted().map(Role::roleName)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
