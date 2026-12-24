package dev.omatheusmesmo.ahem.adapter.in.security;

import java.util.Optional;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.adapter.in.problem.ProblemDocument;
import io.hyperfoil.tools.jjq.mapper.JqMapper;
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
import io.vertx.core.Future;
import io.vertx.ext.web.RoutingContext;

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
    private static final String UNAUTHENTICATED = "This path needs a valid API key or OAuth access token, sent as an"
            + " Authorization Bearer header.";

    private final JqMapper json;

    private final RateLimitFilter rateLimits;

    public ApiKeyAuthenticationMechanism(JqMapper json, RateLimitFilter rateLimits) {
        this.json = json;
        this.rateLimits = rateLimits;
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
     * problem document, or the 429 refusal when the instance has answered too many of them.
     */
    @Override
    public Uni<Boolean> sendChallenge(RoutingContext context) {
        Optional<Future<Void>> refused = rateLimits.refuseUnauthorized(context);
        if (refused.isPresent()) {
            return Uni.createFrom().completionStage(refused.get().toCompletionStage()).replaceWith(true);
        }
        ProblemDocument problem = ProblemDocument.logged(ProblemDocument.ABOUT_BLANK, "Unauthorized", 401,
                UNAUTHENTICATED, context.normalizedPath(), null);
        context.response().setStatusCode(401).putHeader("WWW-Authenticate", "Bearer")
                .putHeader("Content-Type", PROBLEM_JSON);
        context.response().end(json.toJson(problem));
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
