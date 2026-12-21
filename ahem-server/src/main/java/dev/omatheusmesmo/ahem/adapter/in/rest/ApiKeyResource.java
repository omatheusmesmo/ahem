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
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import dev.omatheusmesmo.ahem.adapter.in.security.AuditActorResolver;
import dev.omatheusmesmo.ahem.adapter.in.security.StepUpGuard;
import dev.omatheusmesmo.ahem.api.ApiKeyCreateRequest;
import dev.omatheusmesmo.ahem.api.ApiKeyCreatedResponse;
import dev.omatheusmesmo.ahem.api.ApiKeyResponse;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.security.ApiKeyService;
import dev.omatheusmesmo.ahem.application.security.CreatedApiKey;
import dev.omatheusmesmo.ahem.domain.ApiKey;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/api-keys")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.ADMIN)
public class ApiKeyResource {

    private final ApiKeyService apiKeys;
    private final StepUpGuard stepUp;
    private final AuditService audit;
    private final AuditActorResolver actorResolver;

    public ApiKeyResource(
            ApiKeyService apiKeys,
            StepUpGuard stepUp,
            AuditService audit,
            AuditActorResolver actorResolver) {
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
        Set<Role> roles = request.roles().stream().map(Role::fromRoleName).collect(Collectors.toSet());
        if (roles.contains(Role.APPROVER) || roles.contains(Role.ADMIN)) {
            stepUp.requireRestStepUp(totpCode);
        }
        CreatedApiKey created = apiKeys.create(request.name().strip(), roles, request.expiresAt());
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
        return apiKeys.list(new PageRequest(page, size)).stream().map(ApiKeyResource::toResponse).toList();
    }

    @DELETE
    @Path("/{id}")
    public void revoke(@PathParam("id") UUID id) {
        if (!apiKeys.revoke(id)) {
            throw new NotFoundException("There is no API key " + id);
        }
        AuditActorResolver.ActorInfo actor = actorResolver.current();
        audit.record(actor.actor(), actor.actorType(), "API_KEY_REVOKED", id.toString(), "SUCCESS",
                actor.clientAddress());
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
