package dev.omatheusmesmo.ahem.application.security.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.port.LockdownRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthAuthorizationCodeRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthClientRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthGrantRepository;
import dev.omatheusmesmo.ahem.application.port.OAuthTokenRepository;
import dev.omatheusmesmo.ahem.application.retention.RetentionConfig;
import dev.omatheusmesmo.ahem.application.security.LockdownService;
import dev.omatheusmesmo.ahem.application.security.oauth.OAuthAuthorizationServerService.IssuedTokens;
import dev.omatheusmesmo.ahem.domain.Lockdown;
import dev.omatheusmesmo.ahem.domain.OAuthAuthorizationCode;
import dev.omatheusmesmo.ahem.domain.OAuthClient;
import dev.omatheusmesmo.ahem.domain.OAuthGrant;
import dev.omatheusmesmo.ahem.domain.OAuthToken;
import dev.omatheusmesmo.ahem.domain.Role;
import dev.omatheusmesmo.ahem.support.MutableClock;

class OAuthAuthorizationServerServiceTest {

    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";

    private static final int MAX_UNUSED_CLIENTS = 3;

    private MutableClock clock;
    private OAuthAuthorizationServerService service;
    private Map<UUID, OAuthGrant> grantStore;
    private Map<UUID, OAuthToken> tokenStore;

    @BeforeEach
    void setUp() {
        clock = new MutableClock();
        clock.fix(Instant.parse("2026-12-20T12:00:00Z"));
        Map<String, OAuthClient> clientStore = new HashMap<>();
        Map<UUID, OAuthAuthorizationCode> codeStore = new HashMap<>();
        grantStore = new HashMap<>();
        tokenStore = new HashMap<>();

        OAuthClientRepository clients = new OAuthClientRepository() {
            @Override
            public OAuthClient save(OAuthClient client) {
                clientStore.put(client.id(), client);
                return client;
            }

            @Override
            public Optional<OAuthClient> findById(String id) {
                return Optional.ofNullable(clientStore.get(id));
            }

            @Override
            public long lockAndCountWithoutGrant() {
                return clientStore.values().stream()
                        .filter(client -> grantStore.values().stream()
                                .noneMatch(grant -> grant.clientId().equals(client.id())))
                        .count();
            }
        };
        OAuthAuthorizationCodeRepository codes = new OAuthAuthorizationCodeRepository() {
            @Override
            public void consumeAll(Instant consumedAt) {
                codeStore.clear();
            }

            @Override
            public OAuthAuthorizationCode save(OAuthAuthorizationCode code) {
                codeStore.put(code.id(), code);
                return code;
            }

            @Override
            public Optional<OAuthAuthorizationCode> findByCodeHash(String codeHash) {
                return codeStore.values().stream().filter(c -> c.codeHash().equals(codeHash)).findFirst();
            }

            @Override
            public boolean markConsumed(UUID id, Instant consumedAt) {
                OAuthAuthorizationCode existing = codeStore.get(id);
                if (existing == null || existing.isConsumed()) {
                    return false;
                }
                codeStore.put(id, new OAuthAuthorizationCode(existing.id(), existing.codeHash(), existing.clientId(),
                        existing.redirectUri(), existing.codeChallenge(), existing.codeChallengeMethod(),
                        existing.resource(), existing.role(), existing.createdAt(), existing.expiresAt(), consumedAt));
                return true;
            }
        };
        OAuthGrantRepository grants = new OAuthGrantRepository() {
            @Override
            public void revokeAll(Instant revokedAt, String reason) {
                grantStore.clear();
            }

            @Override
            public OAuthGrant save(OAuthGrant grant) {
                grantStore.put(grant.id(), grant);
                return grant;
            }

            @Override
            public Optional<OAuthGrant> findById(UUID id) {
                return Optional.ofNullable(grantStore.get(id));
            }

            @Override
            public List<OAuthGrant> findAll(PageRequest page) {
                return grantStore.values().stream()
                        .sorted(Comparator.comparing(OAuthGrant::createdAt).reversed())
                        .toList();
            }

            @Override
            public void recordUse(UUID id, Instant usedAt, Instant unlessUsedAfter) {
                OAuthGrant existing = grantStore.get(id);
                if (existing != null && (existing.lastUsedAt() == null || existing.lastUsedAt().isBefore(unlessUsedAfter))) {
                    grantStore.put(id, new OAuthGrant(existing.id(), existing.clientId(), existing.clientName(),
                            existing.role(), existing.resource(), existing.createdAt(), usedAt, existing.revokedAt(),
                            existing.revocationReason()));
                }
            }

            @Override
            public boolean revoke(UUID id, Instant revokedAt, String reason) {
                OAuthGrant existing = grantStore.get(id);
                if (existing == null) {
                    return false;
                }
                grantStore.put(id, existing.revoked(revokedAt, reason));
                return true;
            }
        };
        OAuthTokenRepository tokens = new OAuthTokenRepository() {
            @Override
            public void revokeAll(Instant revokedAt) {
                tokenStore.clear();
            }

            @Override
            public OAuthToken save(OAuthToken token) {
                tokenStore.put(token.id(), token);
                return token;
            }

            @Override
            public Optional<OAuthToken> findByTokenHash(String tokenHash) {
                return tokenStore.values().stream().filter(t -> t.tokenHash().equals(tokenHash)).findFirst();
            }

            @Override
            public boolean markRotated(UUID id, Instant rotatedAt) {
                OAuthToken existing = tokenStore.get(id);
                if (existing == null || existing.isRotated() || existing.isRevoked()) {
                    return false;
                }
                tokenStore.put(id, new OAuthToken(existing.id(), existing.grantId(), existing.tokenHash(),
                        existing.kind(), existing.generation(), existing.createdAt(), existing.expiresAt(), rotatedAt,
                        existing.revokedAt()));
                return true;
            }

            @Override
            public void revokeAllForGrant(UUID grantId, Instant revokedAt) {
                tokenStore.replaceAll((id, token) -> token.grantId().equals(grantId) && !token.isRevoked()
                        ? new OAuthToken(token.id(), token.grantId(), token.tokenHash(), token.kind(),
                                token.generation(), token.createdAt(), token.expiresAt(), token.rotatedAt(), revokedAt)
                        : token);
            }
        };
        OAuthConfig oauthConfig = new OAuthConfig() {
            @Override
            public String publicBaseUrl() {
                return "https://ahem.example.com/";
            }

            @Override
            public Map<String, NetworkClientConfig> networks() {
                return Map.of();
            }

            @Override
            public OAuthSettings oauth() {
                return null;
            }
        };
        OAuthServerConfig serverConfig = new OAuthServerConfig() {
            @Override
            public Duration codeTtl() {
                return Duration.ofMinutes(2);
            }

            @Override
            public Duration accessTokenTtl() {
                return Duration.ofMinutes(15);
            }

            @Override
            public Duration refreshTokenTtl() {
                return Duration.ofDays(30);
            }

            @Override
            public boolean registrationEnabled() {
                return true;
            }
        };
        RetentionConfig retentionConfig = new RetentionConfig() {
            @Override
            public Duration interval() {
                return Duration.ofHours(1);
            }

            @Override
            public int batchSize() {
                return 500;
            }

            @Override
            public Duration auditEvents() {
                return Duration.ofDays(180);
            }

            @Override
            public Duration unusedClientAge() {
                return Duration.ofHours(24);
            }

            @Override
            public Duration expiredGrace() {
                return Duration.ofDays(1);
            }

            @Override
            public Duration revokedGrants() {
                return Duration.ofDays(30);
            }

            @Override
            public int maxUnusedClients() {
                return MAX_UNUSED_CLIENTS;
            }
        };
        LockdownRepository lockdowns = new LockdownRepository() {
            @Override
            public Lockdown read() {
                return Lockdown.never();
            }

            @Override
            public Lockdown readShared() {
                return Lockdown.never();
            }

            @Override
            public Lockdown readForUpdate() {
                return Lockdown.never();
            }

            @Override
            public void save(Lockdown lockdown) {
                throw new UnsupportedOperationException();
            }
        };
        LockdownService lockdownService = new LockdownService(lockdowns, null, null, null, null, null, null, null,
                clock);
        service = new OAuthAuthorizationServerService(clients, codes, grants, tokens,
                new OAuthGrantRevoker(grants, tokens), oauthConfig, serverConfig, retentionConfig, lockdownService,
                clock);
    }

    @Test
    void refusesRegistrationWhenTheClientsWithoutGrantReachTheCapAndAGrantFreesOneSlot() {
        String redirect = "http://127.0.0.1:8765/callback";
        OAuthClient first = service.registerClient("first", List.of(redirect), "none");
        service.registerClient("second", List.of(redirect), "none");
        service.registerClient("third", List.of(redirect), "none");

        OAuthProtocolException refused = assertThrows(OAuthProtocolException.class,
                () -> service.registerClient("fourth", List.of(redirect), "none"));
        assertEquals("temporarily_unavailable", refused.error());
        assertTrue(refused.description().contains("ahem.retention.max-unused-clients"));

        String code = service.issueAuthorizationCode(first.id(), redirect, CHALLENGE, "S256", null, Role.READER);
        service.exchangeAuthorizationCode(code, redirect, first.id(), VERIFIER);

        service.registerClient("fourth", List.of(redirect), "none");
    }

    @Test
    void supportsFullPkceFlowWithDynamicLoopbackPortAndRotationReuseRevocation() {
        var meta = service.metadata();
        assertEquals("https://ahem.example.com", meta.issuer());
        assertEquals(List.of("S256"), meta.codeChallengeMethodsSupported());

        OAuthClient client = service.registerClient("ahem-cli", List.of("http://127.0.0.1:8765/callback"), "none");
        String ephemeralRedirect = "http://127.0.0.1:44123/callback";
        String code = service.issueAuthorizationCode(client.id(), ephemeralRedirect, CHALLENGE, "S256",
                "https://mcp.example.com/mcp", Role.EDITOR);

        IssuedTokens first = service.exchangeAuthorizationCode(code, ephemeralRedirect, client.id(), VERIFIER);
        assertTrue(first.accessToken().startsWith(OAuthTokenSecret.ACCESS_MARKER));
        assertTrue(first.refreshToken().startsWith(OAuthTokenSecret.REFRESH_MARKER));
        assertEquals("editor", first.scope());
        assertTrue(service.authenticateAccessToken(first.accessToken()).isPresent());

        assertThrows(OAuthProtocolException.class,
                () -> service.exchangeAuthorizationCode(code, ephemeralRedirect, client.id(), VERIFIER));

        IssuedTokens second = service.refreshTokens(first.refreshToken(), client.id());
        assertTrue(service.authenticateAccessToken(second.accessToken()).isPresent());

        assertThrows(OAuthProtocolException.class,
                () -> service.refreshTokens(first.refreshToken(), client.id()));
        assertTrue(service.authenticateAccessToken(second.accessToken()).isEmpty());
        OAuthGrant revoked = grantStore.values().iterator().next();
        assertTrue(revoked.isRevoked());
        assertEquals("refresh_token_reuse", revoked.revocationReason());
    }

    @Test
    void rejectsWrongVerifierMismatchedRedirectAndExpiredCode() {
        OAuthClient client = service.registerClient("mcp", List.of("http://[::1]:9000/callback"), "none");
        String redirect = "http://[::1]:50111/callback";
        String code = service.issueAuthorizationCode(client.id(), redirect, CHALLENGE, "S256", null, Role.READER);

        assertThrows(OAuthProtocolException.class,
                () -> service.exchangeAuthorizationCode(code, redirect, client.id(), VERIFIER + "wrong"));
        assertThrows(OAuthProtocolException.class,
                () -> service.exchangeAuthorizationCode(code, "http://[::1]:9000/callback", client.id(), VERIFIER));

        clock.advance(Duration.ofMinutes(3));
        assertThrows(OAuthProtocolException.class,
                () -> service.exchangeAuthorizationCode(code, redirect, client.id(), VERIFIER));
    }

    @Test
    void revokeTokenRevokesEntireFamilyAndIgnoresUnknownToken() {
        service.revokeToken("ahr_unknown_token_012345678901234567890123456789", null);

        OAuthClient client = service.registerClient("ahem-cli", List.of("http://127.0.0.1:8765/callback"), "none");
        String code = service.issueAuthorizationCode(client.id(), "http://127.0.0.1:8765/callback", CHALLENGE, "S256",
                null, Role.READER);
        IssuedTokens tokens = service.exchangeAuthorizationCode(code, "http://127.0.0.1:8765/callback", client.id(),
                VERIFIER);

        service.revokeToken(tokens.refreshToken(), client.id());
        assertTrue(service.authenticateAccessToken(tokens.accessToken()).isEmpty());
        assertThrows(OAuthProtocolException.class,
                () -> service.refreshTokens(tokens.refreshToken(), client.id()));
    }

    @Test
    void rejectsConfidentialClientsAndInsecureRedirectUris() {
        assertThrows(OAuthProtocolException.class, () -> service.registerClient(
                "bad", List.of("https://app.example.com/callback"), "client_secret_basic"));
        assertThrows(OAuthProtocolException.class, () -> service.registerClient(
                "bad", List.of("http://evil.example.com/callback"), "none"));
    }
}
