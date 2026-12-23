package dev.omatheusmesmo.ahem.adapter.out.network.x;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.notContaining;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.UUID;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkAppService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.oauth.OAuthIdentity;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.application.port.CredentialVault;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.CredentialKind;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.NetworkApp;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.support.CapturedLog;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import dev.omatheusmesmo.ahem.support.Rows;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "x-api")
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(XPublisherTest.XPublisherProfile.class)
class XTokenEndpointTest {

    private static final String TOKEN_PATH = "/2/oauth2/token";
    private static final String REVOKE_PATH = "/2/oauth2/revoke";
    private static final String BASIC = basic(OAuthTestResource.X_CLIENT_ID, OAuthTestResource.X_CLIENT_SECRET);
    private static final ResolvedClientCredentials CREDENTIALS = new ResolvedClientCredentials(
            OAuthTestResource.X_CLIENT_ID, Secret.of(OAuthTestResource.X_CLIENT_SECRET), true);

    WireMock wiremock;

    @Inject
    XOAuthProvider provider;

    @Inject
    AccountService accountService;

    @Inject
    NetworkAppService networkApps;

    @Inject
    CredentialVault vault;

    @Inject
    Clock clock;

    @Inject
    OwnerScope ownerScope;

    @BeforeEach
    void stubTokenEndpoint() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        wiremock.register(post(urlEqualTo(TOKEN_PATH))
                .withHeader("Authorization", equalTo(BASIC))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("{\"access_token\":\"issued-access\",\"expires_in\":7200}")));
    }

    @Test
    void disconnectingRevokesBothTokensWithTheHeaderOfTheInstanceApp() {
        stubRevoke(200);
        SocialAccount account = connect(null);
        CapturedLog log = CapturedLog.open();
        try {
            assertTrue(disconnect(account));

            assertNoCredentialsIn(log);
            assertNoTokensIn(log);
        } finally {
            log.close();
        }
        assertRevoked(BASIC, "refresh-" + account.externalId());
        assertRevoked(BASIC, "access-" + account.externalId());
        wiremock.verifyThat(2, postRequestedFor(urlEqualTo(REVOKE_PATH)));
        assertPurged(account);
    }

    @Test
    void theAppThatConnectedTheAccountRevokesItsTokens() {
        stubRevoke(200);
        String clientId = "own-client-" + UUID.randomUUID();
        NetworkApp app = Rows.across(
                () -> networkApps.save(Owners.admin(), Network.X, clientId, Secret.of("own-secret")));
        SocialAccount account = connect(app.id());
        try {
            assertTrue(disconnect(account));

            assertRevoked(basic(clientId, "own-secret"), "refresh-" + account.externalId());
            assertRevoked(basic(clientId, "own-secret"), "access-" + account.externalId());
        } finally {
            Rows.across(() -> {
                networkApps.delete(Owners.admin(), Network.X);
            });
        }
    }

    @Test
    void aFailureAtXStillDisconnectsTheAccountAndTriesBothTokens() {
        stubRevoke(503);
        SocialAccount account = connect(null);
        CapturedLog log = CapturedLog.open();
        try {
            assertTrue(disconnect(account));

            assertTrue(log.text().contains("tokens not revoked at the network"), log.text());
            assertNoCredentialsIn(log);
            assertNoTokensIn(log);
        } finally {
            log.close();
        }
        wiremock.verifyThat(2, postRequestedFor(urlEqualTo(REVOKE_PATH)));
        assertPurged(account);
    }

    @Test
    void codeExchangeAuthenticatesInTheHeaderOnly() {
        CapturedLog log = CapturedLog.open();
        try {
            OAuthTokens tokens = provider.exchangeCode(CREDENTIALS, "the-code", "the-verifier",
                    URI.create("http://localhost:8080/oauth/callback/x"));

            assertEquals("issued-access", tokens.accessToken().reveal());
            assertNoCredentialsIn(log);
        } finally {
            log.close();
        }
        assertCredentialsOnlyInHeader("grant_type=authorization_code");
    }

    @Test
    void refreshAuthenticatesInTheHeaderOnly() {
        CapturedLog log = CapturedLog.open();
        try {
            OAuthTokens tokens = provider.refresh(CREDENTIALS, Secret.of("the-refresh-token"));

            assertEquals("issued-access", tokens.accessToken().reveal());
            assertNoCredentialsIn(log);
        } finally {
            log.close();
        }
        assertCredentialsOnlyInHeader("grant_type=refresh_token");
    }

    private SocialAccount connect(UUID appId) {
        String external = "revoke-" + UUID.randomUUID();
        return Rows.across(() -> accountService.upsertConnectedAccount(Owners.admin(), appId, Network.X,
                new OAuthIdentity(external, "@" + external, "Revoke"),
                new OAuthTokens(Secret.of("access-" + external), clock.instant().plusSeconds(7200),
                        Secret.of("refresh-" + external), null)));
    }

    private boolean disconnect(SocialAccount account) {
        return ownerScope.actingAs(Owners.admin(), () -> accountService.delete(Owners.admin(), account.id()));
    }

    private void stubRevoke(int status) {
        wiremock.register(post(urlEqualTo(REVOKE_PATH))
                .willReturn(aResponse().withStatus(status).withHeader("Content-Type", "application/json")
                        .withBody("{\"revoked\":true}")));
    }

    private void assertRevoked(String authorization, String token) {
        wiremock.verifyThat(1, postRequestedFor(urlEqualTo(REVOKE_PATH))
                .withHeader("Authorization", equalTo(authorization))
                .withRequestBody(equalTo("token=" + token)));
    }

    private void assertPurged(SocialAccount account) {
        assertTrue(Rows.across(() -> accountService.findById(Owners.admin(), account.id())).isEmpty());
        assertTrue(Rows.across(() -> vault.read(account.id(), CredentialKind.ACCESS_TOKEN)).isEmpty());
        assertTrue(Rows.across(() -> vault.read(account.id(), CredentialKind.REFRESH_TOKEN)).isEmpty());
    }

    private static void assertNoTokensIn(CapturedLog log) {
        assertFalse(log.text().contains("access-revoke-"), log.text());
        assertFalse(log.text().contains("refresh-revoke-"), log.text());
    }

    private static String basic(String clientId, String clientSecret) {
        return "Basic " + Base64.getEncoder()
                .encodeToString((clientId + ":" + clientSecret).getBytes(StandardCharsets.US_ASCII));
    }

    private void assertCredentialsOnlyInHeader(String grant) {
        wiremock.verifyThat(1, postRequestedFor(urlEqualTo(TOKEN_PATH))
                .withHeader("Authorization", equalTo(BASIC))
                .withRequestBody(WireMock.containing(grant))
                .withRequestBody(notContaining("client_secret"))
                .withRequestBody(notContaining("client_id"))
                .withRequestBody(notContaining(OAuthTestResource.X_CLIENT_SECRET)));
    }

    private static void assertNoCredentialsIn(CapturedLog log) {
        assertFalse(log.text().contains(OAuthTestResource.X_CLIENT_SECRET), log.text());
        assertFalse(log.text().contains(BASIC.substring("Basic ".length())), log.text());
    }
}
