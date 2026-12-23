package dev.omatheusmesmo.ahem.application.security.oauth;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.port.AppUserRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthAuthorizationCodeRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthClientRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthGrantRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthTokenRepository;
import dev.omatheusmesmo.ahem.application.retention.RetentionConfig;
import dev.omatheusmesmo.ahem.application.security.LockdownService;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AppUser;
import dev.omatheusmesmo.ahem.domain.OAuthAuthorizationCode;
import dev.omatheusmesmo.ahem.domain.OAuthClient;
import dev.omatheusmesmo.ahem.domain.OAuthGrant;
import dev.omatheusmesmo.ahem.domain.OAuthToken;
import dev.omatheusmesmo.ahem.domain.OAuthTokenKind;
import dev.omatheusmesmo.ahem.domain.Role;

/**
 * Shared OAuth 2.1 authorization server supporting RFC 8414 metadata, RFC 7591 dynamic client
 * registration, PKCE S256 authorization codes, rotating refresh tokens with reuse revocation, and
 * RFC 7009 token revocation.
 */
@ApplicationScoped
public class OAuthAuthorizationServerService {

    private static final String AUTH_METHOD_NONE = "none";
    private static final String GRANT_TYPE_AUTHORIZATION_CODE = "authorization_code";
    private static final String GRANT_TYPE_REFRESH_TOKEN = "refresh_token";
    private static final String RESPONSE_TYPE_CODE = "code";
    private static final Duration USE_RESOLUTION = Duration.ofMinutes(1);
    private static final int MAX_CLIENT_NAME_LENGTH = 256;
    private static final int MAX_URI_LENGTH = 2048;
    private static final int MAX_REDIRECT_URIS = 10;

    private final AppUserRepository users;
    private final OAuthClientRepository clients;
    private final OAuthAuthorizationCodeRepository codes;
    private final OAuthGrantRepository grants;
    private final OAuthTokenRepository tokens;
    private final OAuthGrantRevoker revoker;
    private final OAuthConfig oauthConfig;
    private final OAuthServerConfig serverConfig;
    private final RetentionConfig retentionConfig;
    private final LockdownService lockdown;
    private final Clock clock;
    private final SecureRandom random;

    public OAuthAuthorizationServerService(
            OAuthClientRepository clients,
            OAuthAuthorizationCodeRepository codes,
            OAuthGrantRepository grants,
            OAuthTokenRepository tokens,
            OAuthGrantRevoker revoker,
            OAuthConfig oauthConfig,
            OAuthServerConfig serverConfig,
            RetentionConfig retentionConfig,
            LockdownService lockdown,
            AppUserRepository users,
            Clock clock) {
        this.users = users;
        this.clients = clients;
        this.codes = codes;
        this.grants = grants;
        this.tokens = tokens;
        this.revoker = revoker;
        this.oauthConfig = oauthConfig;
        this.serverConfig = serverConfig;
        this.retentionConfig = retentionConfig;
        this.lockdown = lockdown;
        this.clock = clock;
        this.random = new SecureRandom();
    }

    public ServerMetadata metadata() {
        String base = baseUrl();
        return new ServerMetadata(
                base,
                base + "/oauth/authorize",
                base + "/oauth/token",
                serverConfig.registrationEnabled() ? base + "/oauth/register" : null,
                base + "/oauth/revoke",
                List.of(RESPONSE_TYPE_CODE),
                List.of(GRANT_TYPE_AUTHORIZATION_CODE, GRANT_TYPE_REFRESH_TOKEN),
                List.of(PkceVerifier.METHOD_S256),
                List.of(AUTH_METHOD_NONE),
                OAuthScopeRole.allowedScopeNames());
    }

    @Transactional
    public OAuthClient registerClient(String clientName, List<String> redirectUris, String tokenEndpointAuthMethod) {
        if (!serverConfig.registrationEnabled()) {
            throw new OAuthProtocolException(403, "access_denied",
                    "Dynamic client registration is disabled on this instance. Set ahem.oauth-server.registration-enabled"
                            + " (AHEM_OAUTH_SERVER_REGISTRATION_ENABLED) to true to allow clients to register.");
        }
        String method = tokenEndpointAuthMethod == null || tokenEndpointAuthMethod.isBlank()
                ? AUTH_METHOD_NONE
                : tokenEndpointAuthMethod.trim();
        if (!AUTH_METHOD_NONE.equals(method)) {
            throw new OAuthProtocolException(400, "invalid_client_metadata",
                    "Only public clients with token_endpoint_auth_method=none are supported");
        }
        String name = clientName == null || clientName.isBlank() ? "OAuth client" : clientName.trim();
        if (name.length() > MAX_CLIENT_NAME_LENGTH) {
            throw new OAuthProtocolException(400, "invalid_client_metadata",
                    "client_name must not exceed " + MAX_CLIENT_NAME_LENGTH + " characters");
        }
        if (redirectUris == null || redirectUris.isEmpty()) {
            throw new OAuthProtocolException(400, "invalid_redirect_uri",
                    "At least one redirect_uri is required");
        }
        if (redirectUris.size() > MAX_REDIRECT_URIS) {
            throw new OAuthProtocolException(400, "invalid_redirect_uri",
                    "A client may register at most " + MAX_REDIRECT_URIS + " redirect_uris");
        }
        for (String uri : redirectUris) {
            if (uri == null || uri.length() > MAX_URI_LENGTH || !RedirectUriValidator.isAllowedForRegistration(uri)) {
                throw new OAuthProtocolException(400, "invalid_redirect_uri",
                        "Redirect URIs must start with https://, or with http:// followed by localhost, 127.0.0.1"
                                + " or [::1] and any port. No fragment and no user name is allowed.");
            }
        }
        if (clients.lockAndCountWithoutGrant() >= retentionConfig.maxUnusedClients()) {
            throw new OAuthProtocolException(429, "temporarily_unavailable",
                    "This instance already holds the maximum number of registered clients that have no grant."
                            + " They are removed " + retentionConfig.unusedClientAge().toHours()
                            + " hours after registration: try again later, or raise"
                            + " ahem.retention.max-unused-clients (AHEM_RETENTION_MAX_UNUSED_CLIENTS).");
        }
        OAuthClient client = new OAuthClient(OAuthTokenSecret.generateClientId(random), name, redirectUris, method,
                clock.instant());
        return clients.save(client);
    }

    @Transactional
    public AuthorizationContext validateAuthorizationRequest(
            String clientId,
            String redirectUri,
            String responseType,
            String codeChallenge,
            String codeChallengeMethod,
            String scope,
            String resource) {
        if (!RESPONSE_TYPE_CODE.equals(responseType)) {
            throw new OAuthProtocolException(400, "unsupported_response_type", "response_type must be code");
        }
        OAuthClient client = findClientOrFail(clientId);
        if (!RedirectUriValidator.matchesRegistered(client.redirectUris(), redirectUri)) {
            throw new OAuthProtocolException(400, "invalid_request",
                    "redirect_uri does not match registered URIs for this client");
        }
        if (!PkceVerifier.isValidMethod(codeChallengeMethod)) {
            throw new OAuthProtocolException(400, "invalid_request", "code_challenge_method must be S256");
        }
        if (!PkceVerifier.isValidChallenge(codeChallenge)) {
            throw new OAuthProtocolException(400, "invalid_request", "code_challenge is missing or invalid");
        }
        String normalizedResource = normalizeOptional(resource, MAX_URI_LENGTH);
        Role defaultRole = OAuthScopeRole.defaultRequestedRole(scope);
        return new AuthorizationContext(client, redirectUri, codeChallenge, codeChallengeMethod, normalizedResource,
                defaultRole);
    }

    @Transactional
    public String issueAuthorizationCode(
            UUID ownerUserId,
            String clientId,
            String redirectUri,
            String codeChallenge,
            String codeChallengeMethod,
            String resource,
            Role chosenRole) {
        refuseWhileLockedDown();
        AuthorizationContext validated = validateAuthorizationRequest(clientId, redirectUri, RESPONSE_TYPE_CODE,
                codeChallenge, codeChallengeMethod, null, resource);
        if (!OAuthScopeRole.allowedRoles().contains(chosenRole)) {
            throw new OAuthProtocolException(400, "invalid_scope", "Requested role is not allowed");
        }
        AppUser owner = users.lockShared(ownerUserId).filter(AppUser::isActive)
                .orElseThrow(() -> new OAuthProtocolException(400, "access_denied", "This account cannot authorize"));
        if (!owner.effectiveRoles(Role.ADMIN.implied()).contains(chosenRole)) {
            throw new OAuthProtocolException(400, "invalid_scope",
                    "Your account cannot grant the " + chosenRole.roleName() + " role");
        }
        Instant now = clock.instant();
        String plaintextCode = OAuthTokenSecret.generateCode(random);
        OAuthAuthorizationCode entity = new OAuthAuthorizationCode(
                UUID.randomUUID(),
                ownerUserId,
                OAuthTokenSecret.hash(plaintextCode),
                validated.client().id(),
                validated.redirectUri(),
                validated.codeChallenge(),
                validated.codeChallengeMethod(),
                validated.resource(),
                chosenRole,
                now,
                now.plus(serverConfig.codeTtl()),
                null);
        codes.save(entity);
        return plaintextCode;
    }

    @AcrossOwners
    @Transactional
    public IssuedTokens exchangeAuthorizationCode(
            String code,
            String redirectUri,
            String clientId,
            String codeVerifier) {
        refuseWhileLockedDown();
        if (!OAuthTokenSecret.isCodeFormat(code)) {
            throw new OAuthProtocolException(400, "invalid_grant", "Invalid authorization code");
        }
        if (clientId == null || clientId.isBlank()) {
            throw new OAuthProtocolException(400, "invalid_request", "client_id is required");
        }
        if (redirectUri == null || redirectUri.isBlank()) {
            throw new OAuthProtocolException(400, "invalid_request", "redirect_uri is required");
        }
        OAuthAuthorizationCode stored = codes.findByCodeHash(OAuthTokenSecret.hash(code))
                .orElseThrow(() -> new OAuthProtocolException(400, "invalid_grant", "Invalid authorization code"));
        Instant now = clock.instant();
        if (stored.isConsumed() || stored.isExpired(now)) {
            throw new OAuthProtocolException(400, "invalid_grant", "Authorization code is expired or already used");
        }
        if (!stored.clientId().equals(clientId)) {
            throw new OAuthProtocolException(400, "invalid_grant", "client_id does not match authorization code");
        }
        if (!RedirectUriValidator.isExactMatch(stored.redirectUri(), redirectUri)) {
            throw new OAuthProtocolException(400, "invalid_grant", "redirect_uri does not match authorization code");
        }
        if (!PkceVerifier.isValidMethod(stored.codeChallengeMethod())
                || !PkceVerifier.verifyS256(codeVerifier, stored.codeChallenge())) {
            throw new OAuthProtocolException(400, "invalid_grant", "Invalid PKCE code_verifier");
        }
        AppUser owner = activeOwner(stored.ownerUserId());
        if (!codes.markConsumed(stored.id(), now)) {
            throw new OAuthProtocolException(400, "invalid_grant", "Authorization code was already used");
        }
        OAuthClient client = findClientOrFail(clientId);
        OAuthGrant grant = grants.save(new OAuthGrant(
                UUID.randomUUID(),
                stored.ownerUserId(),
                client.id(),
                client.clientName(),
                stored.role(),
                stored.resource(),
                now,
                now,
                null,
                null));
        return mintTokenPair(grant, owner, 1, now);
    }

    @AcrossOwners
    @Transactional
    public IssuedTokens refreshTokens(String refreshToken, String clientId) {
        if (!OAuthTokenSecret.isRefreshTokenFormat(refreshToken)) {
            throw new OAuthProtocolException(400, "invalid_grant", "Invalid refresh token");
        }
        OAuthToken stored = tokens.findByTokenHash(OAuthTokenSecret.hash(refreshToken))
                .filter(token -> token.kind() == OAuthTokenKind.REFRESH)
                .orElseThrow(() -> new OAuthProtocolException(400, "invalid_grant", "Invalid refresh token"));
        OAuthGrant grant = grants.findByTokenGrantId(stored.grantId())
                .orElseThrow(() -> new OAuthProtocolException(400, "invalid_grant", "Grant no longer exists"));
        if (clientId != null && !clientId.isBlank() && !grant.clientId().equals(clientId)) {
            throw new OAuthProtocolException(400, "invalid_grant", "client_id does not match refresh token");
        }
        Instant now = clock.instant();
        if (stored.isRotated() || stored.isRevoked()) {
            revoker.revokeFamily(grant.id(), now, "refresh_token_reuse");
            throw new OAuthProtocolException(400, "invalid_grant", "Refresh token reuse detected; grant revoked");
        }
        if (grant.isRevoked() || stored.isExpired(now)) {
            throw new OAuthProtocolException(400, "invalid_grant", "Refresh token is expired or revoked");
        }
        AppUser owner = activeOwner(grant.ownerUserId());
        if (!tokens.markRotated(stored.id(), now)) {
            revoker.revokeFamily(grant.id(), now, "refresh_token_reuse");
            throw new OAuthProtocolException(400, "invalid_grant", "Refresh token reuse detected; grant revoked");
        }
        grants.recordUse(grant.id(), now, now.minus(USE_RESOLUTION));
        return mintTokenPair(grant, owner, stored.generation() + 1, now);
    }

    @AcrossOwners
    @Transactional
    public Optional<AuthenticatedGrant> authenticateAccessToken(String secret) {
        if (!OAuthTokenSecret.isAccessTokenFormat(secret)) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Optional<OAuthToken> token = tokens.findByTokenHash(OAuthTokenSecret.hash(secret))
                .filter(candidate -> candidate.kind() == OAuthTokenKind.ACCESS)
                .filter(candidate -> candidate.isActive(now));
        if (token.isEmpty()) {
            return Optional.empty();
        }
        Optional<AuthenticatedGrant> grant = grants.findByTokenGrantId(token.get().grantId())
                .filter(candidate -> !candidate.isRevoked())
                .flatMap(candidate -> users.findById(candidate.ownerUserId())
                        .filter(AppUser::isActive)
                        .map(owner -> new AuthenticatedGrant(candidate, owner)));
        grant.ifPresent(found -> grants.recordUse(found.grant().id(), now, now.minus(USE_RESOLUTION)));
        return grant;
    }

    @AcrossOwners
    @Transactional
    public void revokeToken(String token, String clientId) {
        if (token == null || token.isBlank()) {
            return;
        }
        Optional<OAuthToken> found = tokens.findByTokenHash(OAuthTokenSecret.hash(token));
        if (found.isEmpty()) {
            return;
        }
        UUID grantId = found.get().grantId();
        Optional<OAuthGrant> grant = grants.findByTokenGrantId(grantId);
        if (grant.isEmpty()) {
            return;
        }
        if (clientId != null && !clientId.isBlank() && !grant.get().clientId().equals(clientId)) {
            return;
        }
        revoker.revokeFamily(grantId, clock.instant(), "client_revoked");
    }

    @Transactional
    public List<OAuthGrant> listGrants(UUID ownerUserId, PageRequest page) {
        return grants.findByOwner(ownerUserId, page);
    }

    /**
     * @return false when this user has no grant with this id
     */
    public boolean revokeGrant(UUID ownerUserId, UUID grantId, String reason) {
        return grants.findByIdAndOwner(grantId, ownerUserId).isPresent()
                && revoker.revokeFamily(grantId, clock.instant(), reason);
    }

    private AppUser activeOwner(UUID ownerUserId) {
        return users.lockShared(ownerUserId).filter(AppUser::isActive)
                .orElseThrow(() -> new OAuthProtocolException(400, "invalid_grant",
                        "The authorization is expired or revoked"));
    }

    private void refuseWhileLockedDown() {
        if (!lockdown.tryAllowNewGrant()) {
            throw new OAuthProtocolException(400, "access_denied",
                    "Ahem is locked down: no new authorization until the lock down is lifted");
        }
    }

    private IssuedTokens mintTokenPair(OAuthGrant grant, AppUser owner, int generation, Instant now) {
        String accessToken = OAuthTokenSecret.generateAccessToken(random);
        String refreshToken = OAuthTokenSecret.generateRefreshToken(random);
        Duration accessTtl = serverConfig.accessTokenTtl();
        Duration refreshTtl = serverConfig.refreshTokenTtl();
        tokens.save(new OAuthToken(
                UUID.randomUUID(),
                grant.id(),
                OAuthTokenSecret.hash(accessToken),
                OAuthTokenKind.ACCESS,
                generation,
                now,
                now.plus(accessTtl),
                null,
                null));
        tokens.save(new OAuthToken(
                UUID.randomUUID(),
                grant.id(),
                OAuthTokenSecret.hash(refreshToken),
                OAuthTokenKind.REFRESH,
                generation,
                now,
                now.plus(refreshTtl),
                null,
                null));
        String scope = owner.effectiveRoles(grant.grantedRoles()).stream().max(Comparator.naturalOrder())
                .orElse(Role.READER).roleName();
        return new IssuedTokens(accessToken, refreshToken, "Bearer", accessTtl.toSeconds(), scope);
    }

    private OAuthClient findClientOrFail(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            throw new OAuthProtocolException(400, "invalid_client", "client_id is required");
        }
        return clients.findById(clientId)
                .orElseThrow(() -> new OAuthProtocolException(400, "invalid_client", "Unknown client_id"));
    }

    private String baseUrl() {
        String url = oauthConfig.publicBaseUrl().strip();
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String normalizeOptional(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
    }

    /** A grant whose access token was presented, with the current state of its owner. */
    public record AuthenticatedGrant(OAuthGrant grant, AppUser owner) {
    }

    public record ServerMetadata(
            String issuer,
            String authorizationEndpoint,
            String tokenEndpoint,
            String registrationEndpoint,
            String revocationEndpoint,
            List<String> responseTypesSupported,
            List<String> grantTypesSupported,
            List<String> codeChallengeMethodsSupported,
            List<String> tokenEndpointAuthMethodsSupported,
            List<String> scopesSupported) {
    }

    public record AuthorizationContext(
            OAuthClient client,
            String redirectUri,
            String codeChallenge,
            String codeChallengeMethod,
            String resource,
            Role defaultRole) {
    }

    public record IssuedTokens(
            String accessToken,
            String refreshToken,
            String tokenType,
            long expiresIn,
            String scope) {
    }
}
