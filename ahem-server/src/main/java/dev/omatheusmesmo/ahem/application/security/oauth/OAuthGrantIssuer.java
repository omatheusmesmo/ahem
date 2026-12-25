package dev.omatheusmesmo.ahem.application.security.oauth;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthClientRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthGrantRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthTokenRepository;
import dev.omatheusmesmo.ahem.application.security.LockdownService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService.IssuedTokens;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.OAuthClient;
import dev.omatheusmesmo.ahem.domain.OAuthGrant;
import dev.omatheusmesmo.ahem.domain.OAuthToken;
import dev.omatheusmesmo.ahem.domain.OAuthTokenKind;
import dev.omatheusmesmo.ahem.domain.Role;

/**
 * The checks and the writes that every grant type shares: who may grant, and the grant and token pair that come out
 * of it. Callers own the transaction.
 */
@ApplicationScoped
public class OAuthGrantIssuer {

    private final AppUserRepository users;
    private final OAuthClientRepository clients;
    private final OAuthGrantRepository grants;
    private final OAuthTokenRepository tokens;
    private final OAuthConfig oauthConfig;
    private final OAuthServerConfig serverConfig;
    private final LockdownService lockdown;
    private final Clock clock;
    private final SecureRandom random;

    public OAuthGrantIssuer(AppUserRepository users, OAuthClientRepository clients, OAuthGrantRepository grants,
            OAuthTokenRepository tokens, OAuthConfig oauthConfig, OAuthServerConfig serverConfig,
            LockdownService lockdown, Clock clock) {
        this.users = users;
        this.clients = clients;
        this.grants = grants;
        this.tokens = tokens;
        this.oauthConfig = oauthConfig;
        this.serverConfig = serverConfig;
        this.lockdown = lockdown;
        this.clock = clock;
        this.random = new SecureRandom();
    }

    String baseUrl() {
        String url = oauthConfig.publicBaseUrl().strip();
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    OAuthClient requireClient(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            throw new OAuthProtocolException(400, "invalid_client", "client_id is required");
        }
        return clients.findById(clientId)
                .orElseThrow(() -> new OAuthProtocolException(400, "invalid_client", "Unknown client_id"));
    }

    void refuseWhileLockedDown() {
        if (!lockdown.tryAllowNewGrant()) {
            throw new OAuthProtocolException(400, "access_denied",
                    "Ahem is locked down: no new authorization until the lock down is lifted");
        }
    }

    /** Refuses a role that cannot be granted through OAuth, or that the user does not have. */
    void requireMayGrant(UUID ownerUserId, Role role) {
        if (!OAuthScopeRole.allowedRoles().contains(role)) {
            throw new OAuthProtocolException(400, "invalid_scope", "Requested role is not allowed");
        }
        AppUser owner = users.lockShared(ownerUserId).filter(AppUser::isActive)
                .orElseThrow(() -> new OAuthProtocolException(400, "access_denied", "This account cannot authorize"));
        if (!owner.effectiveRoles(Role.ADMIN.implied()).contains(role)) {
            throw new OAuthProtocolException(400, "invalid_scope",
                    "Your account cannot grant the " + role.roleName() + " role");
        }
    }

    AppUser activeOwner(UUID ownerUserId) {
        return users.lockShared(ownerUserId).filter(AppUser::isActive)
                .orElseThrow(() -> new OAuthProtocolException(400, "invalid_grant",
                        "The authorization is expired or revoked"));
    }

    IssuedTokens openGrant(OAuthClient client, AppUser owner, Role role, String resource, Instant now) {
        OAuthGrant grant = grants.save(new OAuthGrant(
                UUID.randomUUID(),
                owner.id(),
                client.id(),
                client.clientName(),
                role,
                resource,
                now,
                now,
                null,
                null));
        return mintTokenPair(grant, owner, 1, now);
    }

    IssuedTokens mintTokenPair(OAuthGrant grant, AppUser owner, int generation, Instant now) {
        String accessToken = OAuthTokenSecret.generateAccessToken(random);
        String refreshToken = OAuthTokenSecret.generateRefreshToken(random);
        save(grant, accessToken, OAuthTokenKind.ACCESS, generation, now, now.plus(serverConfig.accessTokenTtl()));
        save(grant, refreshToken, OAuthTokenKind.REFRESH, generation, now, now.plus(serverConfig.refreshTokenTtl()));
        String scope = owner.effectiveRoles(grant.grantedRoles()).stream().max(Comparator.naturalOrder())
                .orElse(Role.READER).roleName();
        return new IssuedTokens(accessToken, refreshToken, "Bearer", serverConfig.accessTokenTtl().toSeconds(), scope);
    }

    private void save(OAuthGrant grant, String secret, OAuthTokenKind kind, int generation, Instant now,
            Instant expiresAt) {
        tokens.save(new OAuthToken(UUID.randomUUID(), grant.id(), OAuthTokenSecret.hash(secret), kind, generation,
                now, expiresAt, null, null));
    }
}
