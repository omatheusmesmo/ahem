package dev.omatheusmesmo.ahem.application.oauth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.OAuthPendingRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "fake-oauth")
class TokenRefreshTest {

    WireMock wiremock;

    @Inject
    TokenRefreshService refreshService;

    @Inject
    AccountService accountService;

    @Inject
    SocialAccountRepository accountRepository;

    @Inject
    CredentialVault vault;

    @Inject
    OAuthPendingRepository pendingRepository;

    private final List<UUID> createdAccounts = new ArrayList<>();

    @BeforeEach
    void resetStubs() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        createdAccounts.clear();
    }

    @AfterEach
    void cleanAccounts() {
        for (UUID id : createdAccounts) {
            accountService.delete(id);
        }
    }

    @Test
    void refreshesExpiringTokenAndRotatesRefreshToken() {
        Instant now = Instant.now();
        UUID accountId = seedAccount(Network.X, now.plus(Duration.ofMinutes(10)), "old-refresh-" + UUID.randomUUID(),
                now.plus(Duration.ofDays(30)));
        String rotatedAccess = "rotated-access-" + UUID.randomUUID();
        String rotatedRefresh = "rotated-refresh-" + UUID.randomUUID();

        wiremock.register(post(urlEqualTo("/oauth/token"))
                .withRequestBody(containing("grant_type=refresh_token"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"access_token":"%s","expires_in":7200,"refresh_token":"%s","refresh_token_expires_in":2592000}
                                """.formatted(rotatedAccess, rotatedRefresh))));

        refreshService.refreshExpiringTokens();

        assertEquals(AccountStatus.ACTIVE, accountRepository.findById(accountId).orElseThrow().status());
        assertEquals(rotatedAccess, vault.read(accountId, CredentialKind.ACCESS_TOKEN).orElseThrow().secret().reveal());
        assertEquals(rotatedRefresh,
                vault.read(accountId, CredentialKind.REFRESH_TOKEN).orElseThrow().secret().reveal());
    }

    @Test
    void failedRefreshTransitionsAccountToNeedsReauth() {
        Instant now = Instant.now();
        UUID accountId = seedAccount(Network.X, now.plus(Duration.ofMinutes(5)), "bad-refresh-" + UUID.randomUUID(),
                now.plus(Duration.ofDays(30)));

        wiremock.register(post(urlEqualTo("/oauth/token"))
                .withRequestBody(containing("grant_type=refresh_token"))
                .willReturn(aResponse().withStatus(400).withBody("{\"error\":\"invalid_grant\"}")));

        refreshService.refreshExpiringTokens();

        assertEquals(AccountStatus.NEEDS_REAUTH, accountRepository.findById(accountId).orElseThrow().status());
        ApiKeys.asAdmin()
                .when().get("/api/v1/accounts/" + accountId)
                .then()
                .statusCode(200)
                .body("status", equalTo("NEEDS_REAUTH"));

        ApiKeys.asAdmin()
                .queryParam("size", 100)
                .when().get("/api/v1/accounts/health")
                .then()
                .statusCode(200)
                .body("find { it.accountId == '" + accountId + "' }.healthStatus", equalTo("NEEDS_REAUTH"))
                .body("find { it.accountId == '" + accountId + "' }.reauthRequiredBy", notNullValue());
    }

    @Test
    void nonRefreshableExpiringAccountGetsWarningHealthWithoutCallingRefreshAndPrunesExpiredPending() {
        Instant now = Instant.now();
        UUID accountId = seedAccount(Network.INSTAGRAM, now.plus(Duration.ofDays(3)), null, null);

        String expiredState = "expired-pending-" + UUID.randomUUID();
        pendingRepository.save(new OAuthPending(expiredState, Network.X, "verifier",
                URI.create("http://localhost:8080/oauth/callback/x"), now.minusSeconds(900), now.minusSeconds(60)));

        refreshService.refreshExpiringTokens();

        assertEquals(AccountStatus.ACTIVE, accountRepository.findById(accountId).orElseThrow().status());
        assertTrue(pendingRepository.consume(expiredState).isEmpty());

        ApiKeys.asAdmin()
                .queryParam("size", 100)
                .when().get("/api/v1/accounts/health")
                .then()
                .statusCode(200)
                .body("find { it.accountId == '" + accountId + "' }.healthStatus", equalTo("EXPIRING_SOON"))
                .body("find { it.accountId == '" + accountId + "' }.reauthRequiredBy", notNullValue());
    }

    private UUID seedAccount(Network network, Instant accessExpiresAt, String refreshToken, Instant refreshExpiresAt) {
        Instant now = Instant.now();
        UUID id = UUID.randomUUID();
        accountRepository.save(new SocialAccount(id, network, "ext-" + id, "@handle-" + id, "Test",
                AccountStatus.ACTIVE, now, now));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of("access-" + id), accessExpiresAt);
        if (refreshToken != null) {
            vault.store(id, CredentialKind.REFRESH_TOKEN, Secret.of(refreshToken), refreshExpiresAt);
        }
        createdAccounts.add(id);
        return id;
    }
}
