package dev.omatheusmesmo.ahem.adapter.out.network.x;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.BasicCredentials;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import dev.omatheusmesmo.ahem.adapter.out.network.PublishingAuth;
import dev.omatheusmesmo.ahem.application.oauth.TokenRefreshService;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.CapturedLog;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "x-api")
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(XPublisherTest.XPublisherProfile.class)
class XConcurrentRefreshTest {

    private static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");
    private static final String TOKEN_PATH = "/2/oauth2/token";

    WireMock wiremock;

    @Inject
    PublishingAuth auth;

    @Inject
    TokenRefreshService refreshService;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    OwnerScope scope;

    @Inject
    MutableClock clock;

    @Inject
    EntityManager entityManager;

    private UUID accountId;
    private String oldAccess;
    private String oldRefresh;
    private String newAccess;

    @BeforeEach
    void setUp() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        clock.fix(T0);
        accountId = UUID.randomUUID();
        oldAccess = "old-access-" + accountId;
        oldRefresh = "old-refresh-" + accountId;
        newAccess = "new-access-" + accountId;
        Rows.across(() -> {
            accounts.save(new SocialAccount(accountId, Owners.admin(), Network.X, "ext-" + accountId, "@racer", "Racer",
                    AccountStatus.ACTIVE, T0, T0));
            vault.store(accountId, CredentialKind.ACCESS_TOKEN, Secret.of(oldAccess), T0.plus(Duration.ofMinutes(10)));
            vault.store(accountId, CredentialKind.REFRESH_TOKEN, Secret.of(oldRefresh), T0.plus(Duration.ofDays(30)));
        });
    }

    @AfterEach
    void tearDown() {
        clock.reset();
        Rows.across(() -> QuarkusTransaction.requiringNew().run(() -> {
            entityManager.createNativeQuery("delete from credential where account_id = :id")
                    .setParameter("id", accountId).executeUpdate();
            entityManager.createNativeQuery("delete from social_account where id = :id")
                    .setParameter("id", accountId).executeUpdate();
        }));
    }

    @Test
    void twoPublicationsRejectedTogetherRefreshOnce() throws Exception {
        stubSingleUseRefresh();

        List<String> used = together(this::publish, this::publish);

        assertEquals(List.of("Bearer " + newAccess, "Bearer " + newAccess), used);
        assertOneRefresh();
        assertStatus(AccountStatus.ACTIVE);
    }

    @Test
    void scheduledJobAndPublishingRefreshOnce() throws Exception {
        stubSingleUseRefresh();

        together(this::publish, () -> {
            refreshService.refreshExpiringTokens();
            return "scheduled";
        });

        assertOneRefresh();
        assertStatus(AccountStatus.ACTIVE);
        assertEquals(newAccess,
                Rows.across(() -> vault.read(accountId, CredentialKind.ACCESS_TOKEN)).orElseThrow().secret().reveal());
    }

    @Test
    void refusalOfTheStoredTokenIsAskedOnceAndMarksTheAccount() {
        wiremock.register(post(urlEqualTo(TOKEN_PATH))
                .withBasicAuth(OAuthTestResource.X_CLIENT_ID, OAuthTestResource.X_CLIENT_SECRET)
                .willReturn(aResponse().withStatus(400).withFixedDelay(500)
                        .withBody("{\"error\":\"invalid_grant\"}")));

        CapturedLog log = CapturedLog.open();
        try {
            assertThrows(ExecutionException.class, () -> together(this::publish, this::publish));

            assertEquals(1, log.events("account.refresh_failed", "accountId", accountId).size());
            assertFalse(log.text().contains(oldRefresh), log.text());
        } finally {
            log.close();
        }
        assertOneRefresh();
        assertStatus(AccountStatus.NEEDS_REAUTH);
    }

    @Test
    void rejectionOfAnAlreadyReplacedTokenDoesNotMarkTheAccount() {
        stubSingleUseRefresh();
        Function<String, String> rejectedWhileRotating = authorization -> {
            if (authorization.equals("Bearer " + newAccess)) {
                vault.store(accountId, CredentialKind.ACCESS_TOKEN, Secret.of("newest-" + accountId),
                        T0.plus(Duration.ofHours(2)));
            }
            throw unauthorized();
        };

        assertThrows(WebApplicationException.class,
                () -> scope.actingAs(Owners.admin(), () -> auth.call(accountId, rejectedWhileRotating)));

        assertStatus(AccountStatus.ACTIVE);
    }

    private String publish() {
        return scope.actingAs(Owners.admin(), () -> callAsTheOwner());
    }

    private String callAsTheOwner() {
        return auth.call(accountId, authorization -> {
            if (authorization.equals("Bearer " + oldAccess)) {
                throw unauthorized();
            }
            return authorization;
        });
    }

    private static WebApplicationException unauthorized() {
        return new WebApplicationException(Response.Status.UNAUTHORIZED);
    }

    private static List<String> together(Callable<String> first, Callable<String> second) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<String> one = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return first.call();
            });
            Future<String> two = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return second.call();
            });
            return List.of(one.get(30, TimeUnit.SECONDS), two.get(30, TimeUnit.SECONDS));
        }
    }

    private void stubSingleUseRefresh() {
        wiremock.register(post(urlEqualTo(TOKEN_PATH)).inScenario("single-use")
                .withBasicAuth(OAuthTestResource.X_CLIENT_ID, OAuthTestResource.X_CLIENT_SECRET)
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("spent")
                .willReturn(aResponse().withStatus(200).withFixedDelay(500)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"access_token":"%s","expires_in":7200,
                                 "refresh_token":"new-refresh","refresh_token_expires_in":2592000}
                                """.formatted(newAccess))));
        wiremock.register(post(urlEqualTo(TOKEN_PATH)).inScenario("single-use")
                .withBasicAuth(OAuthTestResource.X_CLIENT_ID, OAuthTestResource.X_CLIENT_SECRET)
                .whenScenarioStateIs("spent")
                .willReturn(aResponse().withStatus(400).withBody("{\"error\":\"invalid_grant\"}")));
    }

    private void assertOneRefresh() {
        wiremock.verifyThat(1, postRequestedFor(urlEqualTo(TOKEN_PATH))
                .withBasicAuth(new BasicCredentials(OAuthTestResource.X_CLIENT_ID, OAuthTestResource.X_CLIENT_SECRET))
                .withRequestBody(containing("refresh_token=" + oldRefresh)));
    }

    private void assertStatus(AccountStatus expected) {
        assertEquals(expected, accounts.findByIdAcrossOwners(accountId).orElseThrow().status());
    }
}
