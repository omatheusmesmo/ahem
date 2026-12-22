package dev.omatheusmesmo.ahem.adapter.out.network.linkedin;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import java.net.URL;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusIntegrationTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusIntegrationTest
@TestProfile(LinkedInDocumentPublisherIT.PackagedProfile.class)
class LinkedInVideoPublisherIT {

    @TestHTTPResource(value = "/health/ready", management = true)
    URL readiness;

    @Test
    void packagedApplicationIsReadyWithLinkedInVideoPublisherWiring() {
        given().when().get(readiness).then().statusCode(200).body("status", equalTo("UP"));
    }
}
