package dev.omatheusmesmo.ahem.application.oauth;

import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
@ConnectWireMock(restClient = "instagram-oauth")
@ConnectWireMock(restClient = "instagram-graph")
class InstagramOAuthConnectIT extends InstagramOAuthConnectTest {
}
