package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.net.URL;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@TestProfile(LinkedInDocumentPublisherIT.PackagedProfile.class)
class LinkedInDocumentPublisherIT {

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    @Test
    void packagedApplicationIsReadyWithLinkedInPublisherWiring() {
        given().when().get(readiness).then().statusCode(200).body("status", equalTo("UP"));
    }

    public static final class PackagedProfile implements QuarkusTestProfile {

        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(
                    "quarkus.arc.exclude-types",
                    "dev.omatheusmesmo.ahem.support.FakeLinkedInPublisher,dev.omatheusmesmo.ahem.support.FakeOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramOAuthProvider,dev.omatheusmesmo.ahem.adapter.out.network.instagram.InstagramAccountHealthEnricher");
        }
    }
}
