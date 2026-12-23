package dev.omatheusmesmo.ahem.adapter.out.network.x;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.notContaining;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import jakarta.inject.Inject;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings.ResolvedClientCredentials;
import dev.omatheusmesmo.ahem.application.oauth.OAuthTokens;
import dev.omatheusmesmo.ahem.domain.Secret;
import dev.omatheusmesmo.ahem.support.CapturedLog;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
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
    private static final String BASIC = "Basic " + Base64.getEncoder()
            .encodeToString((OAuthTestResource.X_CLIENT_ID + ":" + OAuthTestResource.X_CLIENT_SECRET)
                    .getBytes(StandardCharsets.US_ASCII));
    private static final ResolvedClientCredentials CREDENTIALS = new ResolvedClientCredentials(
            OAuthTestResource.X_CLIENT_ID, OAuthTestResource.X_CLIENT_SECRET, true);

    WireMock wiremock;

    @Inject
    XOAuthProvider provider;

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
