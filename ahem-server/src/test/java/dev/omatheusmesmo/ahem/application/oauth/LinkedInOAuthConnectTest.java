package dev.omatheusmesmo.ahem.application.oauth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.inject.Inject;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.tomakehurst.wiremock.client.WireMock;

import dev.omatheusmesmo.ahem.support.ApiKeys;
import dev.omatheusmesmo.ahem.support.OAuthTestResource;
import dev.omatheusmesmo.ahem.support.Owners;
import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@QuarkusTestResource(OAuthTestResource.class)
@ConnectWireMock(restClient = "linkedin-oauth")
@ConnectWireMock(restClient = "linkedin-api")
@TestProfile(LinkedInOAuthConnectTest.LinkedInOAuthProfile.class)
class LinkedInOAuthConnectTest {

    WireMock wiremock;

    @Inject
    AccountService accountService;

    private final List<UUID> createdAccounts = new ArrayList<>();

    @BeforeEach
    void resetStubs() {
        wiremock.resetMappings();
        wiremock.resetRequests();
        createdAccounts.clear();
        stubTokenExchange();
        stubUserInfo();
    }

    @AfterEach
    void cleanAccounts() {
        for (UUID id : createdAccounts) {
            accountService.delete(Owners.admin(), id);
        }
    }

    @Test
    void connectStoresAccountAndHealthReportsReauthDate() {
        String authUrl = ApiKeys.asAdmin()
                .when().post("/api/v1/accounts/connect/linkedin")
                .then()
                .statusCode(200)
                .extract().path("authorizationUrl");

        Map<String, String> query = parseQuery(URI.create(authUrl));
        String state = query.get("state");

        given()
                .queryParam("code", "li-auth-code")
                .queryParam("state", state)
                .redirects().follow(false)
                .when().get("/oauth/callback/linkedin")
                .then()
                .statusCode(303);

        String accountIdRaw = ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts")
                .then()
                .statusCode(200)
                .body("find { it.externalId == 'urn:li:person:li-subject' }.network", equalTo("linkedin"))
                .extract().path("find { it.externalId == 'urn:li:person:li-subject' }.id");

        UUID accountId = UUID.fromString(accountIdRaw);
        createdAccounts.add(accountId);

        ApiKeys.withKey(ApiKeys.secretWith("reader"))
                .queryParam("size", 100)
                .when().get("/api/v1/accounts/health")
                .then()
                .statusCode(200)
                .body("find { it.accountId == '" + accountId + "' }.healthStatus", equalTo("HEALTHY"))
                .body("find { it.accountId == '" + accountId + "' }.reauthRequiredBy", notNullValue());
    }

    private void stubTokenExchange() {
        wiremock.register(post(urlEqualTo("/oauth/v2/accessToken"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"access_token":"li-access","expires_in":5184000,"scope":"openid profile w_member_social"}
                                """)));
    }

    private void stubUserInfo() {
        wiremock.register(get(urlPathEqualTo("/v2/userinfo"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"sub":"li-subject","name":"Matheus LinkedIn"}
                                """)));
    }

    public static final class LinkedInOAuthProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.x.XPublisher,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher",
                    "ahem.networks.linkedin.enabled", "true",
                    "ahem.networks.linkedin.client-id", "fake-li-client",
                    "ahem.networks.linkedin.client-secret", "fake-li-secret");
        }
    }

    private static Map<String, String> parseQuery(URI uri) {
        if (uri.getQuery() == null || uri.getQuery().isBlank()) {
            return Map.of();
        }
        return Arrays.stream(uri.getQuery().split("&"))
                .map(part -> part.split("=", 2))
                .collect(Collectors.toMap(
                        pair -> URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                        pair -> pair.length == 1 ? "" : URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
    }
}
