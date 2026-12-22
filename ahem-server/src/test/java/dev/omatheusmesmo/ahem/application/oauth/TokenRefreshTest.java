package dev.omatheusmesmo.ahem.application.oauth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.narayana.jta.QuarkusTransaction;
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

    private final List<UUID> createdAccounts = new ArrayList<>();

    @Inject
    EntityManager entityManager;

    @BeforeEach
    void resetStubs() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        createdAccounts.clear();
    }

    @AfterEach
    void cleanAccounts() {
        for (UUID id : createdAccounts) {
            Rows.across(() -> accountService.delete(Owners.admin(), id));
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

        assertEquals(AccountStatus.ACTIVE,
                Rows.across(() -> accountRepository.findById(Owners.admin(), accountId)).orElseThrow().status());
        assertEquals(rotatedAccess,
                Rows.across(() -> vault.read(accountId, CredentialKind.ACCESS_TOKEN)).orElseThrow().secret().reveal());
        assertEquals(rotatedRefresh,
                Rows.across(() -> vault.read(accountId, CredentialKind.REFRESH_TOKEN)).orElseThrow().secret().reveal());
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

        assertEquals(AccountStatus.NEEDS_REAUTH,
                Rows.across(() -> accountRepository.findById(Owners.admin(), accountId)).orElseThrow().status());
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
    void nonRefreshableExpiringAccountGetsWarningHealthWithoutCallingRefresh() {
        Instant now = Instant.now();
        UUID accountId = seedAccount(Network.INSTAGRAM, now.plus(Duration.ofDays(3)), null, null);

        refreshService.refreshExpiringTokens();

        assertEquals(AccountStatus.ACTIVE,
                Rows.across(() -> accountRepository.findById(Owners.admin(), accountId)).orElseThrow().status());

        ApiKeys.asAdmin()
                .queryParam("size", 100)
                .when().get("/api/v1/accounts/health")
                .then()
                .statusCode(200)
                .body("find { it.accountId == '" + accountId + "' }.healthStatus", equalTo("EXPIRING_SOON"))
                .body("find { it.accountId == '" + accountId + "' }.reauthRequiredBy", notNullValue());
    }

    @Test
    void anAccountWhoseKeyCannotBeReadDoesNotStopTheRefreshOfTheOthers() {
        Instant now = Instant.now();
        UUID broken = seedAccount(Network.X, now.plus(Duration.ofMinutes(5)), "made-up-refresh-a",
                now.plus(Duration.ofDays(30)));
        UUID healthy = seedAccount(Network.X, now.plus(Duration.ofMinutes(5)), "made-up-refresh-b",
                now.plus(Duration.ofDays(30)));
        int keyVersion = setKeyVersion(broken, 999);
        String rotatedAccess = "rotated-access-" + UUID.randomUUID();
        wiremock.register(post(urlEqualTo("/oauth/token"))
                .withRequestBody(containing("grant_type=refresh_token"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"" + rotatedAccess + "\",\"expires_in\":7200}")));

        try {
            refreshService.refreshExpiringTokens();

            assertEquals(rotatedAccess,
                    Rows.across(() -> vault.read(healthy, CredentialKind.ACCESS_TOKEN)).orElseThrow().secret().reveal());
            assertEquals(AccountStatus.ACTIVE,
                    Rows.across(() -> accountRepository.findById(Owners.admin(), broken)).orElseThrow().status());
        } finally {
            setKeyVersion(broken, keyVersion);
        }
    }

    private int setKeyVersion(UUID accountId, int keyVersion) {
        return Rows.across(() -> QuarkusTransaction.requiringNew().call(() -> {
            Number previous = (Number) entityManager
                    .createNativeQuery("select min(key_version) from credential where account_id = :id")
                    .setParameter("id", accountId)
                    .getSingleResult();
            entityManager.createNativeQuery("update credential set key_version = :version where account_id = :id")
                    .setParameter("version", keyVersion)
                    .setParameter("id", accountId)
                    .executeUpdate();
            return previous.intValue();
        }));
    }

    private UUID seedAccount(Network network, Instant accessExpiresAt, String refreshToken, Instant refreshExpiresAt) {
        Instant now = Instant.now();
        UUID id = UUID.randomUUID();
        Rows.across(() -> accountRepository
                .save(new SocialAccount(id, Owners.admin(), network, "ext-" + id, "@handle-" + id, "Test",
                        AccountStatus.ACTIVE, now, now)));
        Rows.across(() -> vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of("access-" + id), accessExpiresAt));
        if (refreshToken != null) {
            Rows.across(() -> vault.store(id, CredentialKind.REFRESH_TOKEN, Secret.of(refreshToken), refreshExpiresAt));
        }
        createdAccounts.add(id);
        return id;
    }
}
