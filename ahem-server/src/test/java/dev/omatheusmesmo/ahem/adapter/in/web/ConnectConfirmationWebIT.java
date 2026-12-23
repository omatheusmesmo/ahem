package dev.omatheusmesmo.ahem.adapter.in.web;

import java.util.Map;

import io.quarkiverse.wiremock.devservice.ConnectWireMock;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@ConnectWireMock(restClient = "instagram-oauth")
@ConnectWireMock(restClient = "instagram-graph")
@TestProfile(ConnectConfirmationWebIT.PackagedProfile.class)
class ConnectConfirmationWebIT extends ConnectConfirmationWebTest {

    public static final class PackagedProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of();
        }
    }
}
