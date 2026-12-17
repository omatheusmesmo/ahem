package io.github.omatheusmesmo.ahem.adapter.in.rest;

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
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import org.jboss.resteasy.reactive.RestResponse;

import io.github.omatheusmesmo.ahem.api.ApiKeyCreateRequest;
import io.github.omatheusmesmo.ahem.api.ApiKeyCreatedResponse;
import io.github.omatheusmesmo.ahem.api.ApiKeyResponse;
import io.github.omatheusmesmo.ahem.application.PageRequest;
import io.github.omatheusmesmo.ahem.application.security.ApiKeyService;
import io.github.omatheusmesmo.ahem.application.security.CreatedApiKey;
import io.github.omatheusmesmo.ahem.domain.ApiKey;
import io.github.omatheusmesmo.ahem.domain.Role;
import io.github.omatheusmesmo.ahem.domain.Roles;

@Path("/api/v1/api-keys")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed(Roles.ADMIN)
public class ApiKeyResource {

    private final ApiKeyService apiKeys;

    public ApiKeyResource(ApiKeyService apiKeys) {
        this.apiKeys = apiKeys;
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public RestResponse<ApiKeyCreatedResponse> create(@Valid @NotNull ApiKeyCreateRequest request) {
        Set<Role> roles = request.roles().stream().map(Role::fromRoleName).collect(Collectors.toSet());
        CreatedApiKey created = apiKeys.create(request.name().strip(), roles);
        ApiKey apiKey = created.apiKey();
        ApiKeyCreatedResponse body = new ApiKeyCreatedResponse(apiKey.id(), apiKey.name(), apiKey.prefix(),
                roleNames(apiKey), apiKey.createdAt(), created.secret());
        return RestResponse.ResponseBuilder.<ApiKeyCreatedResponse> created(URI.create("/api/v1/api-keys/" + apiKey.id()))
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
    }

    private static ApiKeyResponse toResponse(ApiKey apiKey) {
        return new ApiKeyResponse(apiKey.id(), apiKey.name(), apiKey.prefix(), roleNames(apiKey), apiKey.createdAt(),
                apiKey.lastUsedAt(), apiKey.revokedAt());
    }

    private static Set<String> roleNames(ApiKey apiKey) {
        return apiKey.roles().stream().sorted().map(Role::roleName)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
