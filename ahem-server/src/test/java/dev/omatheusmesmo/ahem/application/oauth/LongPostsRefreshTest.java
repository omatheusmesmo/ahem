package dev.omatheusmesmo.ahem.application.oauth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.CapturedLog;
import dev.omatheusmesmo.ahem.support.MutableClock;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@AcrossOwners
@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "x-api")
@ConnectWireMock(restClient = "linkedin-oauth")
@TestProfile(TokenRefreshFailureTest.RefreshFailureProfile.class)
class LongPostsRefreshTest {

    private static final Instant T0 = Instant.parse("2026-12-11T10:00:00Z");
    private static final String USERS_ME = "/2/users/me";

    WireMock wiremock;

    @Inject
    AccountTokenRefresher refresher;

    @Inject
    AccountService accountService;

    @Inject
    SocialAccountRepository accounts;

    @Inject
    CredentialVault vault;

    @Inject
    MutableClock clock;

    private final List<UUID> createdAccounts = new ArrayList<>();

    @BeforeEach
    void reset() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        createdAccounts.clear();
        clock.fix(T0);
        wiremock.register(post(urlPathEqualTo("/2/oauth2/token"))
                .willReturn(json(200, "{\"access_token\":\"renewed-access\",\"expires_in\":7200}")));
    }

    @AfterEach
    void cleanAccounts() {
        for (UUID id : createdAccounts) {
            accountService.delete(Owners.admin(), id);
        }
        clock.reset();
    }

    @Test
    void renewalFollowsTheSubscriptionAndAsksAtMostOnceADay() {
        UUID accountId = seed(Network.X, false);

        answerUsersMe(subscription("Premium"));
        renew(accountId);
        assertTrue(longPosts(accountId));

        answerUsersMe(subscription("None"));
        clock.advance(Duration.ofHours(23));
        renew(accountId);
        assertTrue(longPosts(accountId));
        wiremock.verifyThat(1, getRequestedFor(urlPathEqualTo(USERS_ME)));

        clock.advance(Duration.ofHours(1));
        renew(accountId);
        assertFalse(longPosts(accountId));
        wiremock.verifyThat(2, getRequestedFor(urlPathEqualTo(USERS_ME)));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "500 | {}",
            "429 | {}",
            "200 | not json",
            "200 | {}",
            "200 | {\"data\":{\"id\":\"1\"}}"
    })
    void aLookupWithoutAnAnswerKeepsTheStoredValueAndTheRenewal(int status, String body) {
        UUID accountId = seed(Network.X, true);
        answerUsersMe(json(status, body));
        CapturedLog log = CapturedLog.open();
        try {
            renew(accountId);

            assertFalse(log.text().contains("renewed-access"), log.text());
        } finally {
            log.close();
        }

        assertTrue(longPosts(accountId));
        assertEquals(AccountStatus.ACTIVE, accounts.findByIdAcrossOwners(accountId).orElseThrow().status());
        assertTrue(access(accountId).matches(Secret.of("renewed-access")));

        renew(accountId);
        wiremock.verifyThat(1, getRequestedFor(urlPathEqualTo(USERS_ME)));
    }

    @Test
    void anotherNetworkIsNotAsked() {
        wiremock.register(post(urlPathEqualTo("/oauth/v2/accessToken"))
                .willReturn(json(200, "{\"access_token\":\"renewed-access\",\"expires_in\":7200}")));
        UUID accountId = seed(Network.LINKEDIN, false);

        renew(accountId);

        assertTrue(access(accountId).matches(Secret.of("renewed-access")));
        wiremock.verifyThat(0, getRequestedFor(urlPathEqualTo(USERS_ME)));
    }

    private void renew(UUID accountId) {
        assertTrue(refresher.refresh(accountId, access(accountId)));
    }

    private void answerUsersMe(ResponseDefinitionBuilder response) {
        wiremock.register(get(urlPathEqualTo(USERS_ME)).willReturn(response));
    }

    private static ResponseDefinitionBuilder subscription(String type) {
        return json(200, "{\"data\":{\"id\":\"1\",\"subscription_type\":\"" + type + "\"}}");
    }

    private static ResponseDefinitionBuilder json(int status, String body) {
        return aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody(body);
    }

    private UUID seed(Network network, boolean longPosts) {
        UUID id = UUID.randomUUID();
        accounts.save(new SocialAccount(id, Owners.admin(), network, "ext-" + id, "@handle-" + id, "Test",
                AccountStatus.ACTIVE, T0, T0).withLongPosts(longPosts, T0));
        vault.store(id, CredentialKind.ACCESS_TOKEN, Secret.of("access-" + id), T0.plus(Duration.ofMinutes(5)));
        vault.store(id, CredentialKind.REFRESH_TOKEN, Secret.of("refresh-" + id), T0.plus(Duration.ofDays(30)));
        createdAccounts.add(id);
        return id;
    }

    private Secret access(UUID accountId) {
        return vault.read(accountId, CredentialKind.ACCESS_TOKEN).orElseThrow().secret();
    }

    private boolean longPosts(UUID accountId) {
        return accounts.findByIdAcrossOwners(accountId).orElseThrow().longPosts();
    }
}
