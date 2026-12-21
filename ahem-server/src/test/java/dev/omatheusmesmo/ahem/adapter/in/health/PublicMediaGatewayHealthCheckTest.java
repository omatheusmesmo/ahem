package dev.omatheusmesmo.ahem.adapter.in.health;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

import java.net.URL;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(PublicMediaGatewayHealthCheckTest.HttpBaseUrlProfile.class)
class PublicMediaGatewayHealthCheckTest {

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    @Test
    void readinessWarnsWhenAGatewayNetworkIsEnabledWithoutHttps() {
        given()
                .when().get(readiness)
                .then()
                .statusCode(200)
                .body("checks.find { it.name == 'Public media gateway' }.status", equalTo("UP"))
                .body("checks.find { it.name == 'Public media gateway' }.data.https", equalTo(false))
                .body("checks.find { it.name == 'Public media gateway' }.data.networks", equalTo("instagram"))
                .body("checks.find { it.name == 'Public media gateway' }.data.warning", containsString("https"))
                .body("checks.find { it.name == 'Public media gateway' }.data.warning", containsString("instagram"));
    }

    public static final class HttpBaseUrlProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "ahem.networks.instagram.enabled", "true",
                    "ahem.public-base-url", "http://media.example");
        }
    }
}
