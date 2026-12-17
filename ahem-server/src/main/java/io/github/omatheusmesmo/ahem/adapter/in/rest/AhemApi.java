package io.github.omatheusmesmo.ahem.adapter.in.rest;

import jakarta.ws.rs.core.Application;

import org.eclipse.microprofile.openapi.annotations.OpenAPIDefinition;
import org.eclipse.microprofile.openapi.annotations.enums.SecuritySchemeType;
import org.eclipse.microprofile.openapi.annotations.info.Info;
import org.eclipse.microprofile.openapi.annotations.security.SecurityRequirement;
import org.eclipse.microprofile.openapi.annotations.security.SecurityScheme;

/**
 * Carries the OpenAPI description of the REST API: every operation needs an API key sent as a bearer
 * token.
 */
@OpenAPIDefinition(info = @Info(title = "Ahem API", version = "v1", description = "Self-hosted social publishing: agents draft and schedule, a human approves."), security = @SecurityRequirement(name = AhemApi.API_KEY_SCHEME))
@SecurityScheme(securitySchemeName = AhemApi.API_KEY_SCHEME, type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "ahm_", description = "An Ahem API key, sent as: Authorization: Bearer ahm_...")
public class AhemApi extends Application {

    static final String API_KEY_SCHEME = "apiKey";
}
