package dev.omatheusmesmo.ahem.application.oauth;

import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.junit.QuarkusIntegrationTest;

@QuarkusIntegrationTest
@ConnectWireMock(restClient = "instagram-graph")
class InstagramUnifiedLoginIT extends InstagramUnifiedLoginTest {
}
