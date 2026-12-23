package dev.omatheusmesmo.ahem.application.oauth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;

import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.github.tomakehurst.wiremock.client.MappingBuilder;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.matching.RequestPatternBuilder;

import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.CapturedLog;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.smallrye.health.api.HealthGroup;

@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "x-api")
@ConnectWireMock(restClient = "linkedin-oauth")
@ConnectWireMock(restClient = "instagram-graph")
@ConnectWireMock(restClient = "google-oauth")
@TestProfile(TokenRefreshFailureTest.RefreshFailureProfile.class)
class TokenRefreshFailureTest {

    private static final Instant T0 = Instant.parse("2026-12-10T10:00:00Z");

    WireMock wiremock;

    @Inject
    AccountTokenRefresher refresher;

    @Inject
    TokenRefreshService refreshService;

    @Inject
    AccountService accountService;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    MutableClock clock;

    @Inject
    @HealthGroup("accounts")
    HealthCheck healthGroup;

    private final List<UUID> createdAccounts = new ArrayList<>();

    @BeforeEach
    void reset() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        createdAccounts.clear();
        clock.fix(T0);
    }

    @AfterEach
    void cleanAccounts() {
        for (UUID id : createdAccounts) {
            accountService.delete(Owners.admin(), id);
        }
        clock.reset();
    }

    @ParameterizedTest
    @EnumSource(Network.class)
    void serverErrorLeavesTheAccountConnected(Network network) {
        assertDeferred(network, aResponse().withStatus(500));
        assertDeferred(network, aResponse().withStatus(503));
    }

    @ParameterizedTest
    @EnumSource(Network.class)
    void timeoutLeavesTheAccountConnected(Network network) {
        assertDeferred(network, aResponse().withStatus(200).withFixedDelay(3000));
    }

    @ParameterizedTest
    @EnumSource(Network.class)
    void rateLimitIsHonouredAndLeavesTheAccountConnected(Network network) {
        UUID accountId = seed(network);
        wiremock.register(tokenEndpoint(network)
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "3600")));
        Secret used = access(accountId);

        TokenRefreshDeferredException first = assertThrows(TokenRefreshDeferredException.class,
                () -> refresher.refresh(accountId, used));
        clock.advance(Duration.ofMinutes(59));
        TokenRefreshDeferredException held = assertThrows(TokenRefreshDeferredException.class,
                () -> refresher.refresh(accountId, used));

        assertEquals(Duration.ofHours(1), first.retryAfter());
        assertEquals(Duration.ofMinutes(1), held.retryAfter());
        assertStatus(accountId, AccountStatus.ACTIVE);
        wiremock.verifyThat(1, anyRequestedFor(anyUrl()));
    }

    @ParameterizedTest
    @EnumSource(Network.class)
    void refusedGrantMarksTheAccount(Network network) {
        UUID accountId = seed(network);
        wiremock.register(tokenEndpoint(network).willReturn(json(400, refusal(network))));

        assertThrows(TokenRefusedException.class, () -> refresher.refresh(accountId, access(accountId)));

        assertStatus(accountId, AccountStatus.NEEDS_REAUTH);
        assertFalse(refresher.refresh(accountId, access(accountId)));
    }

    @ParameterizedTest
    @EnumSource(Network.class)
    void otherClientErrorLeavesTheAccountConnected(Network network) {
        assertDeferred(network, json(401, "{\"error\":\"invalid_client\"}"));
        assertDeferred(network, json(400, "{\"error\":\"invalid_request\",\"error_description\":\"missing\"}"));
    }

    @Test
    void repeatedFailuresShowInHealthWhileTheStatusStays() {
        UUID accountId = seed(Network.X);
        wiremock.register(tokenEndpoint(Network.X).willReturn(aResponse().withStatus(503)));

        for (int attempt = 0; attempt < 4; attempt++) {
            refreshService.refreshExpiringTokens();
            clock.advance(Duration.ofMinutes(11));
        }
        assertHealth(accountId, "HEALTHY");
        refreshService.refreshExpiringTokens();

        assertHealth(accountId, "REFRESH_FAILING");
        assertStatus(accountId, AccountStatus.ACTIVE);
        HealthCheckResponse group = healthGroup.call();
        assertTrue(((Number) group.getData().orElseThrow().get("refreshFailingCount")).intValue() >= 1);

        wiremock.resetMappings();
        wiremock.register(tokenEndpoint(Network.X).willReturn(json(200,
                "{\"access_token\":\"new-access\",\"expires_in\":7200,\"refresh_token\":\"new-refresh\"}")));
        clock.advance(Duration.ofMinutes(11));
        refreshService.refreshExpiringTokens();

        assertHealth(accountId, "HEALTHY");
        assertTrue(access(accountId).matches(Secret.of("new-access")));
    }

    @Test
    void scheduledRefreshWaitsForRetryAfter() {
        UUID accountId = seed(Network.X);
        wiremock.register(tokenEndpoint(Network.X)
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "1800")));

        refreshService.refreshExpiringTokens();
        clock.advance(Duration.ofMinutes(10));
        refreshService.refreshExpiringTokens();
        wiremock.verifyThat(1, refreshOf(accountId));

        clock.advance(Duration.ofMinutes(21));
        refreshService.refreshExpiringTokens();
        wiremock.verifyThat(2, refreshOf(accountId));
    }

    @Test
    void passingFailureIsLoggedOnceWithItsFieldsAndWithoutTokens() {
        UUID accountId = seed(Network.X);
        wiremock.register(tokenEndpoint(Network.X).willReturn(aResponse().withStatus(503)));
        CapturedLog log = CapturedLog.open();
        try {
            assertThrows(TokenRefreshDeferredException.class,
                    () -> refresher.refresh(accountId, access(accountId)));

            List<CapturedLog.Line> failed = log.events("account.refresh_failed", "accountId", accountId);
            assertEquals(1, failed.size());
            assertEquals(Owners.admin().toString(), failed.getFirst().get("ownerId"));
            assertEquals("X", failed.getFirst().get("network"));
            assertNotNull(failed.getFirst().get("nextAttemptAt"));
            assertTrue(log.events("account.needs_reauth", "accountId", accountId).isEmpty());
            assertFalse(log.text().contains("refresh-" + accountId), log.text());
        } finally {
            log.close();
        }
    }

    @Test
    void refusalIsLoggedOnceAndAsksForANewConnection() {
        UUID accountId = seed(Network.X);
        wiremock.register(tokenEndpoint(Network.X).willReturn(json(400, refusal(Network.X))));
        CapturedLog log = CapturedLog.open();
        try {
            assertThrows(TokenRefusedException.class, () -> refresher.refresh(accountId, access(accountId)));

            assertEquals(1, log.events("account.refresh_failed", "accountId", accountId).size());
            assertEquals(1, log.events("account.needs_reauth", "accountId", accountId).size());
            assertFalse(log.text().contains("refresh-" + accountId), log.text());
        } finally {
            log.close();
        }
    }

    @Test
    void missingDeveloperAppAsksForANewConnection() {
        clock.reset();
        UUID owner = TestUsers.create("approver").id();
        clock.fix(T0);
        UUID accountId = UUID.randomUUID();
        accounts.save(new SocialAccount(accountId, owner, Network.X, "ext-" + accountId, "@handle-" + accountId, "Test",
                AccountStatus.ACTIVE, T0, T0));
        vault.store(accountId, CredentialKind.ACCESS_TOKEN, Secret.of("access-" + accountId),
                T0.plus(Duration.ofMinutes(5)));
        vault.store(accountId, CredentialKind.REFRESH_TOKEN, Secret.of("refresh-" + accountId),
                T0.plus(Duration.ofDays(30)));
        try {
            assertThrows(NetworkNotConfiguredException.class, () -> refresher.refresh(accountId, access(accountId)));

            assertStatus(accountId, AccountStatus.NEEDS_REAUTH);
            wiremock.verifyThat(0, refreshOf(accountId));
        } finally {
            accountService.delete(owner, accountId);
        }
    }

    private static MappingBuilder tokenEndpoint(Network network) {
        MappingBuilder endpoint = any(anyUrl());
        return network == Network.X ? endpoint.withBasicAuth(OAuthTestResource.X_CLIENT_ID, OAuthTestResource.X_CLIENT_SECRET)
                : endpoint;
    }

    private static RequestPatternBuilder refreshOf(UUID accountId) {
        return anyRequestedFor(anyUrl()).withRequestBody(containing("refresh-" + accountId));
    }

    private void assertDeferred(Network network, ResponseDefinitionBuilder response) {
        wiremock.resetMappings();
        wiremock.register(tokenEndpoint(network).willReturn(response));
        UUID accountId = seed(network);

        assertThrows(TokenRefreshDeferredException.class, () -> refresher.refresh(accountId, access(accountId)));

        assertStatus(accountId, AccountStatus.ACTIVE);
    }

    private static ResponseDefinitionBuilder json(int status, String body) {
        return aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody(body);
    }

    private static String refusal(Network network) {
        return switch (network) {
            case X -> "{\"error\":\"invalid_request\",\"error_description\":\"Value passed for the token was invalid.\"}";
            case LINKEDIN -> """
                    {"error":"invalid_request",
                     "error_description":"The provided authorization grant or refresh token is invalid, expired or revoked"}
                    """;
            case YOUTUBE -> "{\"error\":\"invalid_grant\"}";
            case INSTAGRAM -> "{\"error\":{\"type\":\"OAuthException\",\"code\":190,\"message\":\"expired\"}}";
        };
    }

    private UUID seed(Network network) {
        UUID id = UUID.randomUUID();
        accounts.save(
                new SocialAccount(id, Owners.admin(), network, "ext-" + id, "@handle-" + id, "Test", AccountStatus.ACTIVE, T0,
                        T0));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of("access-" + id), T0.plus(Duration.ofMinutes(5)));
        vault.store(id, CredentialKind.REFRESH_TOKEN, Secret.of("refresh-" + id), T0.plus(Duration.ofDays(30)));
        createdAccounts.add(id);
        return id;
    }

    private Secret access(UUID accountId) {
        return vault.read(accountId, CredentialKind.ACCESS_TOKEN).orElseThrow().secret();
    }

    private void assertStatus(UUID accountId, AccountStatus expected) {
        assertEquals(expected, accounts.findByIdAcrossOwners(accountId).orElseThrow().status());
    }

    private void assertHealth(UUID accountId, String expected) {
        ApiKeys.asAdmin()
                .queryParam("size", 100)
                .when().get("/api/v1/accounts/health")
                .then()
                .statusCode(200)
                .body("find { it.accountId == '" + accountId + "' }.healthStatus", equalTo(expected));
    }

    public static final class RefreshFailureProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.ofEntries(
                    Map.entry("quarkus.arc.exclude-types",
                            "dev.omatheusmesmo.ahem.support.FakeOAuthProvider,"
                                    + "dev.omatheusmesmo.ahem.support.FakeNonRefreshableOAuthProvider,"
                                    + "dev.omatheusmesmo.ahem.support.FakePublisher"),
                    Map.entry("ahem.networks.linkedin.enabled", "true"),
                    Map.entry("ahem.networks.linkedin.client-id", "fake-li-client"),
                    Map.entry("ahem.networks.linkedin.client-secret", "fake-li-secret"),
                    Map.entry("ahem.networks.youtube.enabled", "true"),
                    Map.entry("ahem.networks.youtube.client-id", "fake-yt-client"),
                    Map.entry("ahem.networks.youtube.client-secret", "fake-yt-secret"),
                    Map.entry("quarkus.rest-client.x-api.read-timeout", "1000"),
                    Map.entry("quarkus.rest-client.linkedin-oauth.read-timeout", "1000"),
                    Map.entry("quarkus.rest-client.instagram-graph.read-timeout", "1000"),
                    Map.entry("quarkus.rest-client.google-oauth.read-timeout", "1000"));
        }
    }
}
