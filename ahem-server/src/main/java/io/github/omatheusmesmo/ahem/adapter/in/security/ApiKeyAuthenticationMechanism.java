package io.github.omatheusmesmo.ahem.adapter.in.security;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.security.credential.TokenCredential;
import io.quarkus.security.identity.IdentityProviderManager;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.security.identity.request.AuthenticationRequest;
import io.quarkus.security.identity.request.TokenAuthenticationRequest;
import io.quarkus.vertx.http.runtime.security.ChallengeData;
import io.quarkus.vertx.http.runtime.security.HttpAuthenticationMechanism;
import io.quarkus.vertx.http.runtime.security.HttpCredentialTransport;
import io.quarkus.vertx.http.runtime.security.HttpSecurityUtils;
import io.smallrye.mutiny.Uni;
import io.vertx.ext.web.RoutingContext;
import tools.jackson.databind.json.JsonMapper;

/**
 * Authenticates machine clients that send {@code Authorization: Bearer ahm_...}. A request without
 * that header is left anonymous, so the path policy decides whether it gets a challenge.
 */
@ApplicationScoped
public class ApiKeyAuthenticationMechanism implements HttpAuthenticationMechanism {

    /**
     * Name of this mechanism in {@code quarkus.http.auth.permission.*.auth-mechanism}.
     */
    public static final String SCHEME = "api-key";
    static final String CREDENTIAL_TYPE = "api-key";
    private static final String BEARER = "Bearer ";
    private static final String PROBLEM_JSON = "application/problem+json";

    private final JsonMapper json;

    public ApiKeyAuthenticationMechanism(JsonMapper json) {
        this.json = json;
    }

    @Override
    public Uni<SecurityIdentity> authenticate(RoutingContext context, IdentityProviderManager identityProviders) {
        String authorization = context.request().getHeader("Authorization");
        if (authorization == null || !authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            return Uni.createFrom().nullItem();
        }
        String secret = authorization.substring(BEARER.length()).trim();
        TokenAuthenticationRequest request = new TokenAuthenticationRequest(
                new TokenCredential(secret, CREDENTIAL_TYPE));
        HttpSecurityUtils.setRoutingContextAttribute(request, context);
        return identityProviders.authenticate(request);
    }

    @Override
    public Uni<ChallengeData> getChallenge(RoutingContext context) {
        return Uni.createFrom().item(new ChallengeData(401, "WWW-Authenticate", "Bearer"));
    }

    /**
     * Requests that never reach a REST resource (and so no exception mapper) still get their 401 as a
     * problem document.
     */
    @Override
    public Uni<Boolean> sendChallenge(RoutingContext context) {
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", "about:blank");
        problem.put("status", 401);
        problem.put("title", "Unauthorized");
        problem.put("instance", context.normalizedPath());
        context.response().setStatusCode(401).putHeader("WWW-Authenticate", "Bearer")
                .putHeader("Content-Type", PROBLEM_JSON);
        context.response().end(json.writeValueAsString(problem));
        return Uni.createFrom().item(true);
    }

    @Override
    public Set<Class<? extends AuthenticationRequest>> getCredentialTypes() {
        return Set.of(TokenAuthenticationRequest.class);
    }

    @Override
    public Uni<HttpCredentialTransport> getCredentialTransport(RoutingContext context) {
        return Uni.createFrom()
                .item(new HttpCredentialTransport(HttpCredentialTransport.Type.AUTHORIZATION, "bearer", SCHEME));
    }
}
