package dev.omatheusmesmo.ahem.application.oauth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import dev.omatheusmesmo.ahem.support.TestUsers;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(InstagramTokenRefreshTest.InstagramRefreshProfile.class)
class InstagramTokenRefreshTest {

    private static final Instant ISSUED = Instant.parse("2026-12-01T00:00:00Z");

    WireMock wiremock;

    @Inject
    TokenRefreshService refreshService;

    @Inject
    AccountService accountService;

    @Inject
    PastedTokenService pastedTokens;

    @Inject
    SocialAccountRepository accountRepository;

    @Inject
    CredentialVault vault;

    @Inject
    MutableClock clock;

    private final List<UUID> createdAccounts = new ArrayList<>();

    @BeforeEach
    void resetStubs() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        createdAccounts.clear();
        clock.reset();
    }

    @AfterEach
    void cleanAccounts() {
        clock.reset();
        for (UUID id : createdAccounts) {
            Rows.across(() -> accountService.delete(Owners.admin(), id));
        }
    }

    @Test
    void refreshesATokenThatIsOldEnough() {
        clock.fix(ISSUED);
        UUID accountId = seedAccount(ISSUED.plus(Duration.ofDays(3)));
        String refreshed = "ig-refreshed-" + accountId;
        stubRefresh(refreshed);
        clock.fix(ISSUED.plus(Duration.ofHours(25)));

        refreshService.refreshExpiringTokens();

        assertEquals(AccountStatus.ACTIVE,
                Rows.across(() -> accountRepository.findById(Owners.admin(), accountId)).orElseThrow().status());
        assertEquals(refreshed,
                Rows.across(() -> vault.read(accountId, CredentialKind.ACCESS_TOKEN)).orElseThrow().secret().reveal());
        assertEquals(refreshed,
                Rows.across(() -> vault.read(accountId, CredentialKind.REFRESH_TOKEN)).orElseThrow().secret().reveal());
    }

    @Test
    void skipsATokenYoungerThan24Hours() {
        clock.fix(ISSUED);
        UUID accountId = seedAccount(ISSUED.plus(Duration.ofDays(3)));
        String original = Rows.across(() -> vault.read(accountId, CredentialKind.ACCESS_TOKEN)).orElseThrow().secret().reveal();
        stubRefresh("ig-should-not-replace-" + accountId);
        clock.fix(ISSUED.plus(Duration.ofHours(2)));

        refreshService.refreshExpiringTokens();

        assertEquals(AccountStatus.ACTIVE,
                Rows.across(() -> accountRepository.findById(Owners.admin(), accountId)).orElseThrow().status());
        assertEquals(original,
                Rows.across(() -> vault.read(accountId, CredentialKind.ACCESS_TOKEN)).orElseThrow().secret().reveal());
        assertEquals(original,
                Rows.across(() -> vault.read(accountId, CredentialKind.REFRESH_TOKEN)).orElseThrow().secret().reveal());
    }

    @Test
    void aPastedTokenIsRenewedAfterADayWithoutAnyDeveloperApp() {
        String externalId = "ig-pasted-" + UUID.randomUUID();
        wiremock.register(get(urlPathEqualTo("/v27.0/me"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"user_id":"%s","username":"pasted.ig","account_type":"BUSINESS"}
                                """.formatted(externalId))));
        UUID owner = TestUsers.create("approver").id();
        Instant pastedAt = Instant.now();
        SocialAccount account = Rows.across(
                () -> pastedTokens.connect(owner, Network.INSTAGRAM, Secret.of("ig-pasted-token")));
        try {
            Instant assumed = Rows.across(() -> vault.read(account.id(), CredentialKind.ACCESS_TOKEN)).orElseThrow()
                    .expiresAt();
            assertTrue(Duration.between(pastedAt.plus(Duration.ofDays(7)), assumed).abs().toMinutes() < 5);
            assertEquals(AccountHealthStatus.HEALTHY,
                    Rows.across(() -> accountService.expiry(owner, PageRequest.first(10))).getFirst().healthStatus());
            String refreshed = "ig-renewed-" + account.id();
            stubRefresh(refreshed);

            refreshService.refreshExpiringTokens();
            assertEquals("ig-pasted-token",
                    Rows.across(() -> vault.read(account.id(), CredentialKind.ACCESS_TOKEN)).orElseThrow().secret()
                            .reveal());

            clock.fix(pastedAt.plus(Duration.ofHours(25)));
            refreshService.refreshExpiringTokens();

            assertEquals(refreshed,
                    Rows.across(() -> vault.read(account.id(), CredentialKind.ACCESS_TOKEN)).orElseThrow().secret()
                            .reveal());
        } finally {
            clock.reset();
            Rows.across(() -> {
                accountService.delete(owner, account.id());
                return null;
            });
        }
    }

    private void stubRefresh(String token) {
        wiremock.register(get(urlPathEqualTo("/refresh_access_token"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"access_token":"%s","token_type":"bearer","expires_in":5000000}
                                """.formatted(token))));
    }

    private UUID seedAccount(Instant expiresAt) {
        UUID id = UUID.randomUUID();
        Rows.across(() -> accountRepository
                .save(new SocialAccount(id, Owners.admin(), Network.INSTAGRAM, "ext-" + id, "@ig-" + id, "Instagram",
                        AccountStatus.ACTIVE, ISSUED, ISSUED)));
        Secret token = Secret.of("ig-stored-" + id);
        Rows.across(() -> vault.store(id, CredentialKind.ACCESS_TOKEN, token, expiresAt));
        Rows.across(() -> vault.store(id, CredentialKind.REFRESH_TOKEN, token, expiresAt));
        createdAccounts.add(id);
        return id;
    }

    public static final class InstagramRefreshProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeNonRefreshableOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.linkedin.LinkedInOAuthProvider,"
                            + "dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher");
        }
    }
}
